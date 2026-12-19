package com.watchcompanion.app.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.watchcompanion.app.R
import com.watchcompanion.app.data.remote.ConnectionTestResult
import com.watchcompanion.app.data.remote.discovery.LanServerDiscovery
import com.watchcompanion.app.data.remote.dto.UserProfileDto
import com.watchcompanion.app.data.sync.SyncProgress
import com.watchcompanion.app.data.sync.SyncStep
import com.watchcompanion.app.ui.components.DiscoveredServersSection
import com.watchcompanion.app.ui.components.WatchCard
import com.watchcompanion.app.ui.settings.AutoDetectWifiEffect
import com.watchcompanion.app.ui.settings.hasFineLocationPermission
import com.watchcompanion.app.ui.settings.unavailableWifiReasonResId
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.theme.tabularNumerals

@Composable
fun WelcomeScreen(onConnectServerClick: () -> Unit, onStartOfflineClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Surface(
                modifier = Modifier.size(84.dp),
                shape = CircleShape,
                color = colors.bgSurface,
                border = BorderStroke(1.5.dp, colors.metricEnergy)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Watch,
                        contentDescription = null,
                        tint = colors.metricEnergy,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }

            Text(
                text = stringResource(R.string.onboarding_welcome_title),
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.onboarding_welcome_subtitle),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            WatchCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PrivacyBullet(
                        icon = Icons.Rounded.CloudOff,
                        text = stringResource(R.string.onboarding_bullet_offline)
                    )
                    PrivacyBullet(
                        icon = Icons.Rounded.Sync,
                        text = stringResource(R.string.onboarding_bullet_server)
                    )
                    PrivacyBullet(
                        icon = Icons.Rounded.Lock,
                        text = stringResource(R.string.onboarding_bullet_privacy)
                    )
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onConnectServerClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("welcome_connect_server_btn"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                Text(
                    text = stringResource(R.string.onboarding_cta_connect_server),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }

            OutlinedButton(
                onClick = onStartOfflineClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("welcome_start_offline_btn"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.borderSubtle),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary)
            ) {
                Text(
                    text = stringResource(R.string.onboarding_cta_start_offline),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@Composable
private fun PrivacyBullet(icon: ImageVector, text: String) {
    val colors = WatchTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.metricHrv,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textPrimary
        )
    }
}

@Composable
fun ServerSetupScreen(
    uiState: OnboardingUiState,
    onLocalUrlChange: (String) -> Unit,
    onRemoteUrlChange: (String) -> Unit,
    onApiTokenChange: (String) -> Unit,
    onTestConnection: () -> Unit,
    onContinueClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    lanServerDiscovery: LanServerDiscovery? = null
) {
    val colors = WatchTheme.colors
    val context = LocalContext.current
    var tokenVisible by remember { mutableStateOf(false) }
    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        onTestConnection()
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
            onTestConnection()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        OnboardingHeader(
            title = stringResource(R.string.onboarding_server_title),
            stepBadge = stringResource(R.string.onboarding_step_1_of_3),
            onBackClick = onBackClick
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            DiscoveredServersSection(
                onSelectServer = { server ->
                    onLocalUrlChange(server.baseUrl)
                    if (!server.authRequired || uiState.apiToken.isNotBlank()) {
                        requestLocalNetworkAndTest()
                    }
                },
                discovery = lanServerDiscovery
            )

            OutlinedTextField(
                value = uiState.localServerUrl,
                onValueChange = onLocalUrlChange,
                label = { Text(stringResource(R.string.server_local_url_label)) },
                placeholder = { Text(stringResource(R.string.server_local_url_placeholder)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_local_url_input")
            )

            OutlinedTextField(
                value = uiState.remoteServerUrl,
                onValueChange = onRemoteUrlChange,
                label = { Text(stringResource(R.string.server_remote_url_label)) },
                placeholder = { Text(stringResource(R.string.server_remote_url_placeholder)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_remote_url_input")
            )

            OutlinedTextField(
                value = uiState.apiToken,
                onValueChange = onApiTokenChange,
                label = { Text(stringResource(R.string.server_api_token_label)) },
                supportingText = { Text(stringResource(R.string.server_api_token_helper)) },
                singleLine = true,
                visualTransformation = if (tokenVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { tokenVisible = !tokenVisible }) {
                        Icon(
                            imageVector = if (tokenVisible) {
                                Icons.Rounded.VisibilityOff
                            } else {
                                Icons.Rounded.Visibility
                            },
                            contentDescription = stringResource(R.string.server_toggle_token_visibility)
                        )
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("server_token_input")
            )

            OutlinedButton(
                onClick = ::requestLocalNetworkAndTest,
                enabled = !uiState.isTestingConnection &&
                    (uiState.localServerUrl.isNotBlank() || uiState.remoteServerUrl.isNotBlank()),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("server_test_connection_btn"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, colors.metricEnergy)
            ) {
                if (uiState.isTestingConnection) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = colors.metricEnergy
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.server_testing_connection))
                } else {
                    Text(stringResource(R.string.server_test_connection))
                }
            }

            uiState.connectionTestResult?.let { result ->
                ConnectionTestResultCard(result = result)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Button(
                onClick = onContinueClick,
                enabled = uiState.canProceedFromServerSetup,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("server_continue_btn"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                Text(
                    text = stringResource(R.string.action_continue),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@Composable
internal fun ConnectionTestResultCard(result: ConnectionTestResult, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    val isSuccess = result is ConnectionTestResult.Success
    val accent = if (isSuccess) colors.metricHrv else colors.metricHr

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("connection_test_result_card"),
        shape = RoundedCornerShape(16.dp),
        color = colors.bgElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isSuccess) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when (result) {
                    is ConnectionTestResult.Success -> {
                        Text(
                            text = stringResource(
                                if (result.isLan) R.string.server_connected_lan else R.string.server_connected_vpn
                            ),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.textPrimary
                        )
                        Text(
                            text = if (result.profiles.isEmpty()) {
                                stringResource(R.string.server_profiles_none)
                            } else {
                                pluralStringResource(
                                    R.plurals.server_profiles_found,
                                    result.profiles.size,
                                    result.profiles.size
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                    is ConnectionTestResult.AuthError -> {
                        Text(
                            text = result.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.metricHr
                        )
                    }
                    is ConnectionTestResult.Failure -> {
                        Text(
                            text = result.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.metricHr
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileAndWifiScreen(
    uiState: OnboardingUiState,
    onSelectProfile: (Long) -> Unit,
    onCreateNameChange: (String) -> Unit,
    onCreateUnitSystemChange: (String) -> Unit,
    onCreateProfileOnServer: () -> Unit,
    onToggleCurrentWifi: () -> Unit,
    onRefreshCurrentWifi: () -> Unit,
    onSelectRetentionDays: (Int) -> Unit,
    onSyncAndOpenClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        OnboardingHeader(
            title = stringResource(R.string.onboarding_profile_title),
            stepBadge = stringResource(R.string.onboarding_step_2_of_3),
            onBackClick = onBackClick
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.onboarding_profile_prompt),
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary
            )

            if (uiState.serverProfiles.isEmpty()) {
                WatchCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.onboarding_create_server_profile_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.textPrimary
                        )
                        OutlinedTextField(
                            value = uiState.createProfileName,
                            onValueChange = onCreateNameChange,
                            label = { Text(stringResource(R.string.profile_display_name_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        UnitSystemSelector(
                            selectedUnitSystem = uiState.createProfileUnitSystem,
                            onSelect = onCreateUnitSystemChange
                        )
                        uiState.createProfileError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.metricHr
                            )
                        }
                        Button(
                            onClick = onCreateProfileOnServer,
                            enabled = !uiState.isCreatingProfile && uiState.createProfileName.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(stringResource(R.string.onboarding_create_server_profile_cta))
                        }
                    }
                }
            } else {
                uiState.serverProfiles.forEach { profile ->
                    SelectableProfileCard(
                        profile = profile,
                        selected = profile.userId == uiState.selectedProfileId,
                        onClick = { onSelectProfile(profile.userId) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.onboarding_home_wifi_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.textPrimary
                )
                Text(
                    text = stringResource(R.string.onboarding_step_3_of_3),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textMuted
                )
            }

            OnboardingHomeWifiCard(
                currentSsid = uiState.currentWifiSsid,
                homeWifiSsids = uiState.homeWifiSsids,
                onToggleCurrentWifi = onToggleCurrentWifi,
                onRefreshCurrentWifi = onRefreshCurrentWifi
            )

            Text(
                text = stringResource(R.string.onboarding_retention_title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.textPrimary
            )
            RetentionChipRow(
                selectedDays = uiState.retentionDays,
                onSelectDays = onSelectRetentionDays
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Button(
                onClick = onSyncAndOpenClick,
                enabled = uiState.selectedProfileId != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("onboarding_sync_open_btn"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                Text(
                    text = stringResource(R.string.onboarding_sync_and_open),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@Composable
private fun SelectableProfileCard(profile: UserProfileDto, selected: Boolean, onClick: () -> Unit) {
    val colors = WatchTheme.colors
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("profile_card_${profile.userId}"),
        shape = RoundedCornerShape(20.dp),
        color = colors.bgSurface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) colors.metricEnergy else colors.borderSubtle
        )
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.bgElevated),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = profile.displayName.take(2).uppercase(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.metricEnergy
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = profile.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.textPrimary
                    )
                    Text(
                        text = stringResource(
                            if (profile.unitSystem == "imperial") {
                                R.string.unit_system_imperial
                            } else {
                                R.string.unit_system_metric
                            }
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.textSecondary
                    )
                }
                Text(
                    text = if (!profile.primaryWatchName.isNullOrBlank()) {
                        stringResource(R.string.onboarding_profile_watch_label, profile.primaryWatchName)
                    } else {
                        stringResource(R.string.onboarding_profile_no_watch)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textSecondary
                )
            }
        }
    }
}

@Composable
fun LocalProfileSetupScreen(
    uiState: OnboardingUiState,
    onDisplayNameChange: (String) -> Unit,
    onUnitSystemChange: (String) -> Unit,
    onTimezoneChange: (String) -> Unit,
    onCompleteClick: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    pairedWatchName: String? = null,
    onPairWatchClick: (() -> Unit)? = null
) {
    val colors = WatchTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        OnboardingHeader(
            title = stringResource(R.string.onboarding_local_profile_title),
            stepBadge = null,
            onBackClick = onBackClick
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.onboarding_local_profile_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
            OutlinedTextField(
                value = uiState.localDisplayName,
                onValueChange = onDisplayNameChange,
                label = { Text(stringResource(R.string.profile_display_name_label)) },
                placeholder = { Text(stringResource(R.string.profile_display_name_placeholder)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("local_profile_name_input")
            )
            Text(
                text = stringResource(R.string.profile_unit_system_label),
                style = MaterialTheme.typography.labelLarge,
                color = colors.textPrimary
            )
            UnitSystemSelector(
                selectedUnitSystem = uiState.localUnitSystem,
                onSelect = onUnitSystemChange
            )
            OutlinedTextField(
                value = uiState.localTimezone,
                onValueChange = onTimezoneChange,
                label = { Text(stringResource(R.string.profile_timezone_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (onPairWatchClick != null) {
                OutlinedButton(
                    onClick = onPairWatchClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("local_profile_pair_watch_btn"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, colors.borderSubtle)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Watch,
                        contentDescription = null,
                        tint = if (pairedWatchName != null) colors.metricHrv else colors.metricEnergy,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (pairedWatchName != null) {
                            stringResource(R.string.onboarding_paired_watch_format, pairedWatchName)
                        } else {
                            stringResource(R.string.onboarding_pair_watch_optional)
                        }
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Button(
                onClick = onCompleteClick,
                enabled = uiState.localDisplayName.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("local_profile_start_btn"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.metricEnergy,
                    contentColor = if (colors.isDark) colors.bgCanvas else Color.White
                )
            ) {
                Text(
                    text = stringResource(R.string.onboarding_local_profile_cta),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    }
}

@Composable
fun InitialSyncOverlay(
    profileName: String,
    retentionDays: Int,
    syncProgress: SyncProgress,
    errorMessage: String?,
    onRetryClick: () -> Unit,
    onContinueOfflineClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = WatchTheme.colors
    val pulling = syncProgress as? SyncProgress.Pulling
    val progressFraction = when (syncProgress) {
        is SyncProgress.Pulling -> (syncProgress.progressPercent / 100f).coerceIn(0f, 1f)
        is SyncProgress.Synced -> 1f
        SyncProgress.Pushing -> 0.1f
        else -> 0.05f
    }
    val completedSteps = when (syncProgress) {
        is SyncProgress.Pulling -> syncProgress.completedSteps
        is SyncProgress.Synced -> SyncStep.entries.toSet()
        else -> emptySet()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(48.dp),
            color = colors.metricEnergy,
            strokeWidth = 3.5.dp
        )
        Spacer(modifier = Modifier.height(20.dp))
        Text(
            text = stringResource(R.string.initial_sync_title, profileName.ifBlank { "Profile" }),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.initial_sync_subtitle, retentionDays),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.textSecondary
        )
        Spacer(modifier = Modifier.height(24.dp))

        WatchCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SyncStepRow(
                    label = stringResource(R.string.initial_sync_step_summaries),
                    completed = SyncStep.DAILY_SUMMARIES_AND_ENERGY in completedSteps
                )
                SyncStepRow(
                    label = stringResource(R.string.initial_sync_step_notes),
                    completed = SyncStep.DAILY_NOTES_AND_BODY in completedSteps
                )
                SyncStepRow(
                    label = stringResource(R.string.initial_sync_step_intraday),
                    completed = SyncStep.INTRADAY_VITALS_AND_SLEEP in completedSteps
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .weight(1f)
                            .height(8.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = colors.metricEnergy,
                        trackColor = colors.bgElevated
                    )
                    Text(
                        text = "${pulling?.progressPercent ?: (progressFraction * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium.tabularNumerals(),
                        color = colors.textPrimary
                    )
                }
            }
        }

        if (errorMessage != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.metricHr,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onContinueOfflineClick) {
                    Text(stringResource(R.string.initial_sync_continue_offline))
                }
                Button(onClick = onRetryClick) {
                    Text(stringResource(R.string.action_retry))
                }
            }
        }
    }
}

@Composable
private fun SyncStepRow(label: String, completed: Boolean) {
    val colors = WatchTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = if (completed) Icons.Rounded.CheckCircle else Icons.Rounded.Sync,
            contentDescription = null,
            tint = if (completed) colors.metricHrv else colors.textMuted,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (completed) colors.textPrimary else colors.textSecondary
        )
    }
}

@Composable
private fun OnboardingHeader(title: String, stepBadge: String?, onBackClick: () -> Unit) {
    val colors = WatchTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = colors.textPrimary
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.textPrimary
            )
        }
        if (stepBadge != null) {
            Text(
                text = stepBadge,
                style = MaterialTheme.typography.labelLarge.tabularNumerals(),
                color = colors.textSecondary,
                modifier = Modifier.padding(end = 12.dp)
            )
        }
    }
}

@Composable
internal fun UnitSystemSelector(selectedUnitSystem: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        listOf(
            "metric" to R.string.unit_system_metric,
            "imperial" to R.string.unit_system_imperial
        ).forEach { (value, labelRes) ->
            FilterChip(
                selected = selectedUnitSystem == value,
                onClick = { onSelect(value) },
                label = { Text(stringResource(labelRes)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.metricEnergy.copy(alpha = 0.2f),
                    selectedLabelColor = colors.metricEnergy
                )
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RetentionChipRow(selectedDays: Int, onSelectDays: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = WatchTheme.colors
    val options = listOf(
        30 to R.string.retention_1m,
        90 to R.string.retention_3m,
        180 to R.string.retention_6m,
        365 to R.string.retention_1y,
        730 to R.string.retention_2y,
        1095 to R.string.retention_3y
    )
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        options.forEach { (days, labelRes) ->
            FilterChip(
                selected = selectedDays == days,
                onClick = { onSelectDays(days) },
                modifier = Modifier.testTag("retention_chip_$days"),
                label = { Text(stringResource(labelRes)) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = colors.metricEnergy.copy(alpha = 0.2f),
                    selectedLabelColor = colors.metricEnergy
                )
            )
        }
    }
}

@Composable
private fun OnboardingHomeWifiCard(
    currentSsid: String?,
    homeWifiSsids: Set<String>,
    onToggleCurrentWifi: () -> Unit,
    onRefreshCurrentWifi: () -> Unit
) {
    val colors = WatchTheme.colors
    val context = LocalContext.current
    val isCurrentSsidSelected = currentSsid != null && currentSsid in homeWifiSsids
    var detectFeedbackResId by remember { mutableStateOf<Int?>(null) }

    AutoDetectWifiEffect(
        currentWifiSsid = currentSsid,
        onRefreshCurrentWifi = onRefreshCurrentWifi,
        onFeedbackChange = { detectFeedbackResId = it }
    )

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onRefreshCurrentWifi()
            detectFeedbackResId = unavailableWifiReasonResId(context)
        } else {
            detectFeedbackResId = R.string.settings_wifi_permission_denied
        }
    }

    WatchCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    text = if (currentSsid != null) {
                        stringResource(R.string.onboarding_current_wifi_format, currentSsid)
                    } else {
                        stringResource(R.string.onboarding_current_wifi_unavailable)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary
                )
            }
            if (currentSsid != null) {
                OutlinedButton(
                    onClick = onToggleCurrentWifi,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = stringResource(
                            if (isCurrentSsidSelected) {
                                R.string.onboarding_home_wifi_added
                            } else {
                                R.string.onboarding_use_current_wifi
                            }
                        )
                    )
                }
            } else {
                OutlinedButton(
                    onClick = {
                        if (hasFineLocationPermission(context)) {
                            onRefreshCurrentWifi()
                            detectFeedbackResId = unavailableWifiReasonResId(context)
                        } else {
                            locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        }
                    },
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(text = stringResource(R.string.settings_wifi_detect_button))
                }
                detectFeedbackResId?.let { feedbackRes ->
                    Text(
                        text = stringResource(feedbackRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textSecondary
                    )
                }
            }
            Text(
                text = stringResource(R.string.onboarding_home_wifi_helper),
                style = MaterialTheme.typography.bodySmall,
                color = colors.textSecondary
            )
        }
    }
}
