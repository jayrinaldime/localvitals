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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import com.watchcompanion.app.BuildConfig
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.BleHandoffState
import com.watchcompanion.app.data.local.entity.AvatarSyncState
import com.watchcompanion.app.data.local.entity.OFFLINE_USER_ID
import com.watchcompanion.app.data.local.entity.UserProfileEntity
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.data.remote.discovery.LanServerDiscovery
import com.watchcompanion.app.data.remote.dto.ScaleInfoDto
import com.watchcompanion.app.domain.ProfileUnits
import com.watchcompanion.app.ui.components.DiscoveredServersSection
import com.watchcompanion.app.ui.components.SectionHeader
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.onboarding.ConnectionTestResultCard
import com.watchcompanion.app.ui.onboarding.RetentionChipRow
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals
import com.watchcompanion.app.ui.watch.WatchPairingSheetHost
import com.watchcompanion.app.ui.watch.WatchSectionCallbacks
import com.watchcompanion.app.ui.watch.WatchUiState
import com.watchcompanion.app.ui.watch.rememberBlePermissionGate
import com.watchcompanion.app.ui.watch.watchSettingsSectionItems
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeParseException
import java.util.Locale

@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onSelectThemeMode: (ThemeMode) -> Unit,
    onSelectRetentionDays: (Int) -> Unit,
    onSwitchProfile: (UserProfileEntity) -> Unit,
    onUpdateProfileDetails: (String, String, String, Int?, String?) -> Unit,
    onCreateProfile: (String, String, String, Int?, String?, () -> Unit) -> Unit,
    onRefreshProfiles: (Boolean) -> Unit,
    onLinkOfflineProfile: (UserProfileEntity, () -> Unit) -> Unit,
    onClearProfileActionError: () -> Unit,
    onPickAvatar: (android.content.ContentResolver, android.net.Uri) -> Unit,
    onRemoveAvatar: () -> Unit,
    onTestServerConnection: (String, String, String) -> Unit,
    onClearServerTestResult: () -> Unit,
    onSaveServerConfig: (String, String, String, Boolean) -> Unit,
    onAddHomeWifiSsid: (String) -> Unit,
    onRemoveHomeWifiSsid: (String) -> Unit,
    onRefreshCurrentWifi: () -> Unit,
    onOpenLicensesClick: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleOpenFoodFacts: (Boolean) -> Unit = {},
    onUpdateProfileDetailsWithUnits: (
        (String, String, String, Int?, String?, String?, String?, String?, String?) -> Unit
    )? = null,
    onCreateProfileWithUnits: (
        (String, String, String, Int?, String?, String?, String?, String?, String?, () -> Unit) -> Unit
    )? = null,
    onRefreshScales: () -> Unit = {},
    onSyncScaleNow: (String) -> Unit = {},
    onToggleTapeHapticChime: (Boolean) -> Unit = {},
    onSelectTapeOfflinePolicy: (String) -> Unit = {},
    onSaveCustomTapeParts: (Map<String, String>) -> Unit = {},
    onBackClick: (() -> Unit)? = null,
    watchUiState: WatchUiState = WatchUiState(),
    watchCallbacks: WatchSectionCallbacks = WatchSectionCallbacks(),
    lanServerDiscovery: LanServerDiscovery? = null,
    hasBlePermissionsOverride: Boolean? = null
) {
    val colors = WatchTheme.colors
    val bleGate = rememberBlePermissionGate(
        onDeny = watchCallbacks.onBlePermissionDeny,
        hasPermissionsOverride = hasBlePermissionsOverride
    )
    var showProfileSheet by remember { mutableStateOf(false) }
    var showAddProfileSheet by remember { mutableStateOf(false) }
    var showServerSheet by remember { mutableStateOf(false) }
    var showWifiSheet by remember { mutableStateOf(false) }
    var showCustomTapePartsSheet by remember { mutableStateOf(false) }
    val hasServerConfigured = uiState.localServerUrl.isNotBlank() || uiState.remoteServerUrl.isNotBlank()

    val latestRefreshScales by rememberUpdatedState(onRefreshScales)
    LaunchedEffect(hasServerConfigured) {
        if (hasServerConfigured) {
            latestRefreshScales()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .then(if (onBackClick != null) Modifier.statusBarsPadding().navigationBarsPadding() else Modifier)
            .testTag("settings_screen")
    ) {
        if (onBackClick != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.testTag("settings_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.action_back),
                        tint = colors.textPrimary
                    )
                }
                Text(
                    text = stringResource(R.string.nav_settings),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.textPrimary,
                    modifier = Modifier.testTag("settings_top_bar_title")
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("settings_list"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { SectionHeader(title = stringResource(R.string.settings_section_profile)) }
            item {
                ProfileSummaryCard(
                    profile = uiState.activeProfile,
                    avatarFile = uiState.avatarFile,
                    onClick = {
                        onClearProfileActionError()
                        if (hasServerConfigured) {
                            onRefreshProfiles(true)
                        }
                        showProfileSheet = true
                    }
                )
            }
            item { SectionHeader(title = stringResource(R.string.settings_section_watch)) }
            watchSettingsSectionItems(
                uiState = watchUiState,
                callbacks = watchCallbacks,
                bleGate = bleGate
            )
            item {
                SectionHeader(
                    title = stringResource(R.string.settings_section_smart_scale),
                    modifier = Modifier.testTag("settings_section_smart_scale")
                )
            }
            item {
                SmartScaleSectionCard(
                    scales = uiState.scales,
                    activeUserId = uiState.activeProfile?.userId,
                    hasServerConfigured = hasServerConfigured,
                    isLoading = uiState.isLoadingScales,
                    isSyncing = uiState.isSyncingScale,
                    syncMessage = uiState.scaleSyncMessage,
                    scaleError = uiState.scaleError,
                    nowEpochSeconds = uiState.nowEpochSeconds,
                    onRefresh = onRefreshScales,
                    onSyncNow = onSyncScaleNow
                )
            }
            item {
                SectionHeader(
                    title = stringResource(R.string.settings_section_smart_tape),
                    modifier = Modifier.testTag("settings_section_smart_tape")
                )
            }
            item {
                SmartTapeSectionCard(
                    nearby = uiState.tapeNearby,
                    lastSeenEpochSec = uiState.tapeLastSeenEpochSec,
                    nowEpochSeconds = uiState.nowEpochSeconds,
                    customParts = uiState.tapeCustomParts,
                    hapticChimeEnabled = uiState.tapeHapticChimeEnabled,
                    offlinePolicy = uiState.tapeOfflinePolicy,
                    onEditCustomParts = { showCustomTapePartsSheet = true },
                    onToggleHapticChime = onToggleTapeHapticChime,
                    onSelectOfflinePolicy = onSelectTapeOfflinePolicy
                )
            }
            item {
                SectionHeader(
                    title = stringResource(R.string.settings_section_server),
                    modifier = Modifier.testTag("settings_section_server")
                )
            }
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
            item { SectionHeader(title = stringResource(R.string.settings_section_diet_scanner)) }
            item {
                DietScannerSectionCard(
                    openFoodFactsEnabled = uiState.openFoodFactsEnabled,
                    onToggleOpenFoodFacts = onToggleOpenFoodFacts
                )
            }
            item {
                SectionHeader(
                    title = stringResource(R.string.settings_section_theme_about),
                    modifier = Modifier.testTag("settings_section_theme_about")
                )
            }
            item {
                ThemeAboutSectionCard(
                    themeMode = uiState.themeMode,
                    onSelectThemeMode = onSelectThemeMode,
                    onOpenLicensesClick = onOpenLicensesClick
                )
            }
        }
    }

    if (showProfileSheet) {
        ProfileEditorSheet(
            activeProfile = uiState.activeProfile,
            profiles = uiState.profiles,
            avatarFile = uiState.avatarFile,
            currentYear = uiState.currentYear,
            hasServerConfigured = hasServerConfigured,
            isRefreshingProfiles = uiState.isRefreshingProfiles,
            profileActionError = uiState.profileActionError,
            onDismiss = { showProfileSheet = false },
            onSwitchProfile = {
                onSwitchProfile(it)
                showProfileSheet = false
            },
            onLinkOfflineProfile = { target ->
                onLinkOfflineProfile(target) {
                    showProfileSheet = false
                }
            },
            onRefreshProfiles = { onRefreshProfiles(false) },
            onOpenAddProfile = {
                onClearProfileActionError()
                showProfileSheet = false
                showAddProfileSheet = true
            },
            onSaveDetails = { name, units, tz, birthYear, birthDate, sex, wUnit, hUnit, tUnit ->
                if (onUpdateProfileDetailsWithUnits != null) {
                    onUpdateProfileDetailsWithUnits(
                        name,
                        units,
                        tz,
                        birthYear,
                        sex,
                        wUnit,
                        hUnit,
                        tUnit,
                        birthDate
                    )
                } else {
                    onUpdateProfileDetails(name, units, tz, birthYear, sex)
                }
                showProfileSheet = false
            },
            onPickAvatar = onPickAvatar,
            onRemoveAvatar = onRemoveAvatar
        )
    }

    if (showAddProfileSheet) {
        AddProfileSheet(
            currentYear = uiState.currentYear,
            isCreating = uiState.isCreatingProfile,
            errorMessage = uiState.profileActionError,
            onDismiss = {
                onClearProfileActionError()
                showAddProfileSheet = false
            },
            onCreate = { name, units, tz, birthYear, birthDate, sex, wUnit, hUnit, tUnit ->
                if (onCreateProfileWithUnits != null) {
                    onCreateProfileWithUnits(
                        name,
                        units,
                        tz,
                        birthYear,
                        sex,
                        wUnit,
                        hUnit,
                        tUnit,
                        birthDate
                    ) {
                        showAddProfileSheet = false
                    }
                } else {
                    onCreateProfile(name, units, tz, birthYear, sex) {
                        showAddProfileSheet = false
                    }
                }
            }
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
            onDismiss = { showServerSheet = false },
            lanServerDiscovery = lanServerDiscovery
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

    WatchPairingSheetHost(
        uiState = watchUiState,
        callbacks = watchCallbacks,
        hasBlePermissionsOverride = hasBlePermissionsOverride
    )

    if (showCustomTapePartsSheet) {
        CustomBodyPartsSheet(
            initialLabels = uiState.tapeCustomParts,
            onSave = { updated ->
                onSaveCustomTapeParts(updated)
                showCustomTapePartsSheet = false
            },
            onDismiss = { showCustomTapePartsSheet = false }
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
private fun DietScannerSectionCard(openFoodFactsEnabled: Boolean, onToggleOpenFoodFacts: (Boolean) -> Unit) {
    val colors = WatchTheme.colors
    WatchCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_off_lookup_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.textPrimary
                )
                Text(
                    text = stringResource(R.string.settings_off_lookup_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            Switch(
                checked = openFoodFactsEnabled,
                onCheckedChange = onToggleOpenFoodFacts,
                modifier = Modifier.testTag("settings_open_food_facts_switch")
            )
        }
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
    currentYear: Int,
    hasServerConfigured: Boolean,
    isRefreshingProfiles: Boolean,
    profileActionError: String?,
    onDismiss: () -> Unit,
    onSwitchProfile: (UserProfileEntity) -> Unit,
    onLinkOfflineProfile: (UserProfileEntity) -> Unit,
    onRefreshProfiles: () -> Unit,
    onOpenAddProfile: () -> Unit,
    onSaveDetails: (String, String, String, Int?, String?, String?, String, String, String) -> Unit,
    onPickAvatar: (android.content.ContentResolver, android.net.Uri) -> Unit,
    onRemoveAvatar: () -> Unit
) {
    val colors = WatchTheme.colors
    val context = LocalContext.current
    var displayName by remember(activeProfile?.userId) { mutableStateOf(activeProfile?.displayName.orEmpty()) }
    val resolvedUnits = remember(activeProfile?.userId) {
        ProfileUnits.resolve(
            activeProfile?.unitSystem,
            activeProfile?.weightUnit,
            activeProfile?.heightUnit,
            activeProfile?.tapeUnit
        )
    }
    var weightUnit by remember(activeProfile?.userId) { mutableStateOf(resolvedUnits.weightUnit.dbValue) }
    var heightUnit by remember(activeProfile?.userId) { mutableStateOf(resolvedUnits.heightUnit.dbValue) }
    var tapeUnit by remember(activeProfile?.userId) { mutableStateOf(resolvedUnits.tapeUnit.dbValue) }
    val unitSystem = if (weightUnit == "lb" && heightUnit == "ft_in") "imperial" else "metric"
    var timezone by remember(activeProfile?.userId) { mutableStateOf(activeProfile?.timezone ?: "UTC") }
    var birthDateInput by remember(activeProfile?.userId) {
        mutableStateOf(activeProfile?.birthDate ?: activeProfile?.birthYear?.toString().orEmpty())
    }
    var sex by remember(activeProfile?.userId) { mutableStateOf(activeProfile?.sex) }
    val (parsedBirthDate, parsedBirthYear, isBirthDateValid) = parseBirthDateInput(birthDateInput)
    val isOfflineActive = activeProfile?.userId == OFFLINE_USER_ID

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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_profile_modal_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )

            ProfileAvatarPickerRow(
                displayName = displayName,
                avatarFile = avatarFile,
                onPickAvatarClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onRemoveAvatar = onRemoveAvatar
            )

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text(stringResource(R.string.profile_display_name_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            IndependentUnitsPicker(
                weightUnit = weightUnit,
                onWeightUnitChange = { weightUnit = it },
                heightUnit = heightUnit,
                onHeightUnitChange = { heightUnit = it },
                tapeUnit = tapeUnit,
                onTapeUnitChange = { tapeUnit = it }
            )
            OutlinedTextField(
                value = timezone,
                onValueChange = { timezone = it },
                label = { Text(stringResource(R.string.profile_timezone_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            BirthDateField(
                value = birthDateInput,
                onValueChange = { birthDateInput = it },
                parsedDate = parsedBirthDate,
                parsedYear = parsedBirthYear,
                isValid = isBirthDateValid,
                currentYear = currentYear
            )
            SexSelector(selectedSex = sex, onSelect = { sex = it })

            Button(
                onClick = {
                    onSaveDetails(
                        displayName,
                        unitSystem,
                        timezone,
                        parsedBirthYear,
                        parsedBirthDate,
                        sex,
                        weightUnit,
                        heightUnit,
                        tapeUnit
                    )
                },
                enabled = displayName.isNotBlank() && isBirthDateValid && activeProfile != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_save_btn"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(stringResource(R.string.action_save))
            }

            ProfileSwitcherSection(
                activeProfile = activeProfile,
                profiles = profiles,
                hasServerConfigured = hasServerConfigured,
                isRefreshingProfiles = isRefreshingProfiles,
                profileActionError = profileActionError,
                isOfflineActive = isOfflineActive,
                onSwitchProfile = onSwitchProfile,
                onLinkOfflineProfile = onLinkOfflineProfile,
                onRefreshProfiles = onRefreshProfiles,
                onOpenAddProfile = onOpenAddProfile
            )
        }
    }
}

@Composable
private fun ProfileAvatarPickerRow(
    displayName: String,
    avatarFile: File?,
    onPickAvatarClick: () -> Unit,
    onRemoveAvatar: () -> Unit
) {
    val colors = WatchTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ProfileAvatarCircle(
            displayName = displayName,
            avatarFile = avatarFile,
            sizeDp = 56
        )
        OutlinedButton(onClick = onPickAvatarClick) {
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
}

@Composable
private fun ProfileSwitcherSection(
    activeProfile: UserProfileEntity?,
    profiles: List<UserProfileEntity>,
    hasServerConfigured: Boolean,
    isRefreshingProfiles: Boolean,
    profileActionError: String?,
    isOfflineActive: Boolean,
    onSwitchProfile: (UserProfileEntity) -> Unit,
    onLinkOfflineProfile: (UserProfileEntity) -> Unit,
    onRefreshProfiles: () -> Unit,
    onOpenAddProfile: () -> Unit
) {
    val colors = WatchTheme.colors
    val showLinkHeader = isOfflineActive && profiles.any { it.userId > 0L }
    val sectionTitleRes = if (showLinkHeader) {
        R.string.settings_profile_link_server_title
    } else {
        R.string.settings_profile_switch_title
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider(color = colors.borderSubtle)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(sectionTitleRes),
                style = MaterialTheme.typography.labelLarge,
                color = colors.textSecondary
            )
            if (hasServerConfigured) {
                ProfileDirectoryActions(
                    isRefreshingProfiles = isRefreshingProfiles,
                    onRefreshProfiles = onRefreshProfiles,
                    onOpenAddProfile = onOpenAddProfile
                )
            }
        }

        if (showLinkHeader) {
            Text(
                text = stringResource(R.string.settings_profile_link_server_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
        if (!hasServerConfigured) {
            Text(
                text = stringResource(R.string.settings_profile_server_required),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted
            )
        }
        if (!profileActionError.isNullOrBlank()) {
            Text(
                text = profileActionError,
                style = MaterialTheme.typography.bodySmall,
                color = colors.metricHr
            )
        }

        profiles.forEach { profile ->
            val isActive = profile.userId == activeProfile?.userId
            val canLinkOffline = isOfflineActive && profile.userId > 0L
            Surface(
                onClick = { if (canLinkOffline) onLinkOfflineProfile(profile) else onSwitchProfile(profile) },
                shape = RoundedCornerShape(12.dp),
                color = if (isActive) colors.metricEnergy.copy(alpha = 0.16f) else colors.bgSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_switch_item_${profile.userId}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ProfileAvatarCircle(displayName = profile.displayName, avatarFile = null, sizeDp = 30)
                    Text(
                        text = profile.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isActive) {
                        Text(
                            text = stringResource(R.string.settings_profile_active_badge),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.metricEnergy
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileDirectoryActions(
    isRefreshingProfiles: Boolean,
    onRefreshProfiles: () -> Unit,
    onOpenAddProfile: () -> Unit
) {
    val colors = WatchTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = onRefreshProfiles,
            enabled = !isRefreshingProfiles,
            modifier = Modifier.testTag("profile_refresh_btn")
        ) {
            if (isRefreshingProfiles) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.settings_profile_refresh),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        TextButton(onClick = onOpenAddProfile, modifier = Modifier.testTag("profile_add_btn")) {
            Icon(imageVector = Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text(stringResource(R.string.settings_profile_add))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddProfileSheet(
    currentYear: Int,
    isCreating: Boolean,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onCreate: (String, String, String, Int?, String?, String?, String, String, String) -> Unit
) {
    val colors = WatchTheme.colors
    var displayName by remember { mutableStateOf("") }
    var weightUnit by remember { mutableStateOf("kg") }
    var heightUnit by remember { mutableStateOf("cm") }
    var tapeUnit by remember { mutableStateOf("cm") }
    val unitSystem = if (weightUnit == "lb" && heightUnit == "ft_in") "imperial" else "metric"
    var timezone by remember { mutableStateOf(ZoneId.systemDefault().id) }
    var birthDateInput by remember { mutableStateOf("") }
    var sex by remember { mutableStateOf<String?>(null) }
    val (parsedBirthDate, parsedBirthYear, isBirthDateValid) = parseBirthDateInput(birthDateInput)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.bgElevated,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_profile_add_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.textPrimary
            )
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text(stringResource(R.string.profile_display_name_label)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_profile_name_input")
            )
            IndependentUnitsPicker(
                weightUnit = weightUnit,
                onWeightUnitChange = { weightUnit = it },
                heightUnit = heightUnit,
                onHeightUnitChange = { heightUnit = it },
                tapeUnit = tapeUnit,
                onTapeUnitChange = { tapeUnit = it }
            )
            OutlinedTextField(
                value = timezone,
                onValueChange = { timezone = it },
                label = { Text(stringResource(R.string.profile_timezone_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            BirthDateField(
                value = birthDateInput,
                onValueChange = { birthDateInput = it },
                parsedDate = parsedBirthDate,
                parsedYear = parsedBirthYear,
                isValid = isBirthDateValid,
                currentYear = currentYear
            )
            SexSelector(selectedSex = sex, onSelect = { sex = it })

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.metricHr
                )
            }

            Button(
                onClick = {
                    onCreate(
                        displayName,
                        unitSystem,
                        timezone,
                        parsedBirthYear,
                        parsedBirthDate,
                        sex,
                        weightUnit,
                        heightUnit,
                        tapeUnit
                    )
                },
                enabled = displayName.isNotBlank() && isBirthDateValid && !isCreating,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("add_profile_create_btn"),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (isCreating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = if (colors.isDark) colors.bgCanvas else Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_profile_creating))
                } else {
                    Text(stringResource(R.string.settings_profile_create_cta))
                }
            }
        }
    }
}

private fun parseBirthDateInput(raw: String): Triple<String?, Int?, Boolean> {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return Triple(null, null, true)
    if (trimmed.length == 4 && trimmed.all { it.isDigit() }) {
        val year = trimmed.toIntOrNull()
        val valid = year != null && year in SettingsViewModel.MIN_BIRTH_YEAR..SettingsViewModel.MAX_BIRTH_YEAR
        return Triple(null, if (valid) year else null, valid)
    }
    if (!Regex("""^\d{4}-\d{2}-\d{2}$""").matches(trimmed)) {
        return Triple(null, null, false)
    }
    return try {
        val parsed = LocalDate.parse(trimmed)
        val valid = parsed.year in SettingsViewModel.MIN_BIRTH_YEAR..SettingsViewModel.MAX_BIRTH_YEAR
        Triple(if (valid) parsed.toString() else null, if (valid) parsed.year else null, valid)
    } catch (_: DateTimeParseException) {
        Triple(null, null, false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthDateField(
    value: String,
    onValueChange: (String) -> Unit,
    parsedDate: String?,
    parsedYear: Int?,
    isValid: Boolean,
    currentYear: Int
) {
    var showDatePicker by remember { mutableStateOf(false) }
    val labelText = if (parsedYear != null && parsedYear <= currentYear) {
        stringResource(R.string.profile_birth_date_age_format, currentYear - parsedYear)
    } else {
        stringResource(R.string.profile_birth_date_label)
    }
    OutlinedTextField(
        value = value,
        onValueChange = { next ->
            if (next.length <= 10 && next.all { it.isDigit() || it == '-' }) {
                onValueChange(next)
            }
        },
        label = { Text(labelText) },
        trailingIcon = {
            IconButton(onClick = { showDatePicker = true }) {
                Icon(
                    imageVector = Icons.Rounded.CalendarToday,
                    contentDescription = stringResource(R.string.profile_birth_date_pick_cd)
                )
            }
        },
        isError = !isValid,
        supportingText = if (!isValid) {
            { Text(stringResource(R.string.profile_birth_date_error)) }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile_birth_year_input")
    )

    if (showDatePicker) {
        val initialMillis = remember(parsedDate, parsedYear) {
            val seedDate = when {
                parsedDate != null -> runCatching { LocalDate.parse(parsedDate) }.getOrNull()
                parsedYear != null -> LocalDate.of(parsedYear, 1, 1)
                else -> LocalDate.of((currentYear - 30).coerceAtLeast(1900), 1, 1)
            }
            seedDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val picked = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC)
                                .toLocalDate()
                            onValueChange(picked.toString())
                        }
                        showDatePicker = false
                    }
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun SexSelector(selectedSex: String?, onSelect: (String?) -> Unit) {
    val colors = WatchTheme.colors
    val options: List<Pair<String?, Int>> = listOf(
        null to R.string.profile_sex_unspecified,
        "male" to R.string.profile_sex_male,
        "female" to R.string.profile_sex_female,
        "other" to R.string.profile_sex_other
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.profile_sex_label),
            style = MaterialTheme.typography.bodySmall,
            color = colors.textSecondary
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (value, labelRes) ->
                SegmentedButton(
                    selected = selectedSex == value,
                    onClick = { onSelect(value) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                    label = {
                        Text(
                            text = stringResource(labelRes),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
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
    onDismiss: () -> Unit,
    lanServerDiscovery: LanServerDiscovery? = null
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
            DiscoveredServersSection(
                onSelectServer = { server ->
                    localUrl = server.baseUrl
                    if (!server.authRequired || hasExistingToken || tokenInput.isNotBlank()) {
                        requestLocalNetworkAndTest()
                    }
                },
                discovery = lanServerDiscovery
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

@Composable
private fun IndependentUnitsPicker(
    weightUnit: String,
    onWeightUnitChange: (String) -> Unit,
    heightUnit: String,
    onHeightUnitChange: (String) -> Unit,
    tapeUnit: String,
    onTapeUnitChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        UnitSegmentedRow(
            label = stringResource(R.string.settings_unit_weight_label),
            options = listOf(
                "kg" to stringResource(R.string.settings_unit_kg),
                "lb" to stringResource(R.string.settings_unit_lb)
            ),
            selected = weightUnit,
            onSelect = onWeightUnitChange
        )
        UnitSegmentedRow(
            label = stringResource(R.string.settings_unit_height_label),
            options = listOf(
                "cm" to stringResource(R.string.settings_unit_cm),
                "ft_in" to stringResource(R.string.settings_unit_ft_in)
            ),
            selected = heightUnit,
            onSelect = onHeightUnitChange
        )
        UnitSegmentedRow(
            label = stringResource(R.string.settings_unit_tape_label),
            options = listOf(
                "cm" to stringResource(R.string.settings_unit_cm),
                "in" to stringResource(R.string.settings_unit_in)
            ),
            selected = tapeUnit,
            onSelect = onTapeUnitChange
        )
    }
}

@Composable
private fun UnitSegmentedRow(
    label: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit
) {
    val colors = WatchTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.textSecondary
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { idx, (value, title) ->
                SegmentedButton(
                    selected = selected == value,
                    onClick = { onSelect(value) },
                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = options.size)
                ) {
                    Text(title)
                }
            }
        }
    }
}

@Suppress("CyclomaticComplexMethod", "LongMethod")
@Composable
private fun SmartScaleSectionCard(
    scales: List<ScaleInfoDto>,
    activeUserId: Long?,
    hasServerConfigured: Boolean,
    isLoading: Boolean,
    isSyncing: Boolean,
    syncMessage: String?,
    scaleError: String?,
    nowEpochSeconds: Long,
    onRefresh: () -> Unit,
    onSyncNow: (String) -> Unit
) {
    val colors = WatchTheme.colors
    WatchCard(modifier = Modifier.testTag("settings_smart_scale_card")) {
        if (!hasServerConfigured) {
            Text(
                text = stringResource(R.string.settings_scale_offline),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textMuted
            )
            return@WatchCard
        }

        if (isLoading && scales.isEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(
                    text = stringResource(R.string.settings_scale_syncing),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
            return@WatchCard
        }

        if (scales.isEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_scale_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = colors.metricEnergy
                    )
                }
            }
            return@WatchCard
        }

        scales.forEachIndexed { idx, scale ->
            if (idx > 0) {
                HorizontalDivider(
                    color = colors.borderSubtle,
                    modifier = Modifier.padding(vertical = 10.dp)
                )
            }
            val assignedSlot = scale.slots.firstOrNull { it.userId != null && it.userId == activeUserId }
            val cooldownActive = scale.cooldownUntilUtc != null &&
                nowEpochSeconds > 0L &&
                scale.cooldownUntilUtc > nowEpochSeconds
            val lastSyncText = scale.lastSyncUtc?.let { ts ->
                java.time.Instant.ofEpochSecond(ts)
                    .atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.getDefault()))
            } ?: stringResource(R.string.settings_scale_never_synced)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = scale.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary
                        )
                        Text(
                            text = scale.deviceMac,
                            style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                            color = colors.textMuted
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        scale.batteryPct?.let { bat ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = colors.metricHrv.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_scale_battery_format, bat),
                                    style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                                    color = colors.metricHrv,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        assignedSlot?.let { slot ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = colors.metricEnergy.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_scale_slot_format, slot.slotIndex),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.metricEnergy,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.settings_scale_last_sync_format, lastSyncText),
                        style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                        color = colors.textSecondary
                    )
                    Text(
                        text = stringResource(
                            R.string.settings_scale_attempts_format,
                            scale.attemptsToday,
                            scale.settings.maxDailyAttempts
                        ),
                        style = MaterialTheme.typography.labelSmall.tabularNumerals(),
                        color = colors.textSecondary
                    )
                }

                Text(
                    text = stringResource(
                        if (cooldownActive) R.string.settings_scale_cooldown_active else R.string.settings_scale_ready
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (cooldownActive) colors.metricSteps else colors.metricHrv
                )

                if (syncMessage != null && syncMessage.startsWith("inserted:")) {
                    val count = syncMessage.removePrefix("inserted:").toIntOrNull() ?: 0
                    Text(
                        text = stringResource(R.string.settings_scale_sync_success_format, count),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.metricHrv
                    )
                }

                if (!scaleError.isNullOrBlank()) {
                    val displayError = if (scaleError.contains("was not found", ignoreCase = true)) {
                        stringResource(R.string.settings_scale_error_not_found)
                    } else {
                        scaleError
                    }
                    Text(
                        text = displayError,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.stressHigh
                    )
                }

                Button(
                    onClick = { onSyncNow(scale.deviceMac) },
                    enabled = hasServerConfigured && !isSyncing,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_scale_sync_btn")
                ) {
                    Text(
                        text = stringResource(
                            if (isSyncing) R.string.settings_scale_syncing else R.string.settings_scale_sync_now
                        ),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartTapeSectionCard(
    nearby: Boolean,
    lastSeenEpochSec: Long?,
    nowEpochSeconds: Long,
    customParts: Map<String, String>,
    hapticChimeEnabled: Boolean,
    offlinePolicy: String,
    onEditCustomParts: () -> Unit,
    onToggleHapticChime: (Boolean) -> Unit,
    onSelectOfflinePolicy: (String) -> Unit
) {
    val colors = WatchTheme.colors
    val statusText = when {
        nearby -> stringResource(R.string.settings_tape_status_nearby)
        lastSeenEpochSec != null && lastSeenEpochSec > 0L -> {
            val dateLabel = formatSettingsRelativeTime(
                nowEpochSeconds = nowEpochSeconds,
                targetEpochSeconds = lastSeenEpochSec
            )
            stringResource(R.string.settings_tape_status_last_seen, dateLabel)
        }
        else -> stringResource(R.string.settings_tape_status_never_seen)
    }
    WatchCard(modifier = Modifier.testTag("settings_smart_tape_card")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_tape_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = stringResource(R.string.settings_tape_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (nearby) colors.metricHrv else colors.textSecondary,
                    fontWeight = FontWeight.SemiBold
                )
            }

            HorizontalDivider(color = colors.borderSubtle)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onEditCustomParts)
                    .padding(vertical = 4.dp)
                    .testTag("settings_tape_custom_parts_row"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            R.string.settings_tape_custom_parts_format,
                            customParts.size
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = stringResource(R.string.settings_tape_custom_parts_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textMuted
                    )
                }
                Text(
                    text = stringResource(R.string.action_edit),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.metricEnergy,
                    fontWeight = FontWeight.SemiBold
                )
            }

            HorizontalDivider(color = colors.borderSubtle)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_tape_haptic_chime),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary
                )
                Switch(
                    checked = hapticChimeEnabled,
                    onCheckedChange = onToggleHapticChime
                )
            }

            HorizontalDivider(color = colors.borderSubtle)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.settings_tape_offline_policy_title),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = offlinePolicy == AppPreferences.TAPE_OFFLINE_POLICY_ASK,
                        onClick = { onSelectOfflinePolicy(AppPreferences.TAPE_OFFLINE_POLICY_ASK) },
                        label = { Text(stringResource(R.string.settings_tape_offline_ask)) }
                    )
                    FilterChip(
                        selected = offlinePolicy == AppPreferences.TAPE_OFFLINE_POLICY_IGNORE,
                        onClick = { onSelectOfflinePolicy(AppPreferences.TAPE_OFFLINE_POLICY_IGNORE) },
                        label = { Text(stringResource(R.string.settings_tape_offline_ignore)) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomBodyPartsSheet(
    initialLabels: Map<String, String>,
    onSave: (Map<String, String>) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = WatchTheme.colors
    var slot1 by remember(initialLabels) { mutableStateOf(initialLabels["custom_1"].orEmpty()) }
    var slot2 by remember(initialLabels) { mutableStateOf(initialLabels["custom_2"].orEmpty()) }
    var slot3 by remember(initialLabels) { mutableStateOf(initialLabels["custom_3"].orEmpty()) }
    var slot4 by remember(initialLabels) { mutableStateOf(initialLabels["custom_4"].orEmpty()) }
    var slot5 by remember(initialLabels) { mutableStateOf(initialLabels["custom_5"].orEmpty()) }
    var slot6 by remember(initialLabels) { mutableStateOf(initialLabels["custom_6"].orEmpty()) }
    val fields = listOf(
        1 to (slot1 to { v: String -> slot1 = v }),
        2 to (slot2 to { v: String -> slot2 = v }),
        3 to (slot3 to { v: String -> slot3 = v }),
        4 to (slot4 to { v: String -> slot4 = v }),
        5 to (slot5 to { v: String -> slot5 = v }),
        6 to (slot6 to { v: String -> slot6 = v })
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.bgSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(
                    R.string.settings_tape_custom_parts_format,
                    fields.count { it.second.first.isNotBlank() }
                ),
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary,
                fontWeight = FontWeight.SemiBold
            )
            fields.forEach { (idx, state) ->
                OutlinedTextField(
                    value = state.first,
                    onValueChange = { if (it.length <= 40) state.second(it) },
                    label = { Text(stringResource(R.string.settings_tape_custom_slot_format, idx)) },
                    placeholder = { Text(stringResource(R.string.settings_tape_custom_slot_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = {
                        onSave(
                            mapOf(
                                "custom_1" to slot1,
                                "custom_2" to slot2,
                                "custom_3" to slot3,
                                "custom_4" to slot4,
                                "custom_5" to slot5,
                                "custom_6" to slot6
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.metricEnergy),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(stringResource(R.string.action_save))
                }
            }
        }
    }
}
