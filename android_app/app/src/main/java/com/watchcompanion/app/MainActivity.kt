package com.watchcompanion.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.watchcompanion.app.ble.BleHandoffState
import com.watchcompanion.app.ble.BleSyncStatus
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.data.prefs.AppPreferences
import com.watchcompanion.app.data.sync.SyncProgress
import com.watchcompanion.app.ui.components.SyncStatusDetails
import com.watchcompanion.app.ui.components.SyncStatusState
import com.watchcompanion.app.ui.navigation.WatchAppShell
import com.watchcompanion.app.ui.theme.WatchTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as WatchCompanionApp).container
        setContent {
            WatchCompanionRoot(container = container)
        }
    }
}

@Composable
private fun WatchCompanionRoot(container: AppContainer) {
    val prefs by container.preferencesRepository.preferencesFlow
        .collectAsStateWithLifecycle(initialValue = null)
    val syncProgress by container.syncCoordinator.syncProgress
        .collectAsStateWithLifecycle()
    val bleSyncStatus by container.watchBleManager.bleSyncStatus
        .collectAsStateWithLifecycle()
    val handoffState by container.bleHandoffController.handoffState
        .collectAsStateWithLifecycle()
    val pendingCount by container.database.dashboardDao().getPendingCount()
        .collectAsStateWithLifecycle(initialValue = 0)
    val profiles by container.database.profileDao().observeProfiles()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Foreground-only sync lifecycle (AD-005): start Wi-Fi monitor & trigger sync on ON_RESUME
    DisposableEffect(lifecycleOwner, container) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> container.bleHandoffController.startMonitoring()
                Lifecycle.Event.ON_RESUME -> {
                    if (prefs?.onboardingCompleted == true) {
                        container.syncCoordinator.triggerForegroundSync()
                    }
                }
                Lifecycle.Event.ON_STOP -> container.bleHandoffController.stopMonitoring()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            container.bleHandoffController.stopMonitoring()
        }
    }

    val currentPrefs = prefs ?: return
    val activeProfile = profiles.firstOrNull { it.userId == currentPrefs.activeUserId }
        ?: profiles.firstOrNull { it.isDefault }
    val activeAssignments by container.database.profileDao()
        .observeActiveAssignments(activeProfile?.userId ?: -1L)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val activeAvatarFile = activeProfile?.let { profile ->
        profile.localAvatarPath?.let { container.avatarStorage.getAvatarFile(profile.userId) }
    }
    val syncStatusDetails = buildSyncStatusDetails(
        prefs = currentPrefs,
        syncProgress = syncProgress,
        bleSyncStatus = bleSyncStatus,
        handoffState = handoffState,
        pendingCount = pendingCount,
        nowEpochSeconds = container.clock.nowEpochSeconds()
    )

    WatchTheme(themeMode = currentPrefs.themeMode) {
        WatchAppShell(
            themeMode = currentPrefs.themeMode,
            onThemeModeChange = { nextMode ->
                coroutineScope.launch {
                    container.preferencesRepository.setThemeMode(nextMode)
                }
            },
            container = container,
            isSetupComplete = currentPrefs.onboardingCompleted,
            syncStatusDetails = syncStatusDetails,
            onSyncNowClick = {
                if (handoffState !is BleHandoffState.AtHome && activeAssignments.isNotEmpty()) {
                    coroutineScope.launch { container.watchBleManager.syncWatch() }
                } else {
                    container.syncCoordinator.triggerForegroundSync()
                }
            },
            profileInitials = activeProfile?.displayName?.take(2),
            profileAvatarFile = activeAvatarFile
        )
    }
}

@Composable
private fun buildSyncStatusDetails(
    prefs: AppPreferences,
    syncProgress: SyncProgress,
    bleSyncStatus: BleSyncStatus,
    handoffState: BleHandoffState,
    pendingCount: Int,
    nowEpochSeconds: Long
): SyncStatusDetails {
    val hasServer = prefs.localServerUrl.isNotBlank() || prefs.remoteServerUrl.isNotBlank()
    val lastServerSyncEpoch = (syncProgress as? SyncProgress.Synced)?.syncedAtUtc
    val relativeServerSync = lastServerSyncEpoch?.let { formatRelativeTime(nowEpochSeconds, it) }
    val relativeWatchSync = prefs.lastWatchSyncUtc?.let { formatRelativeTime(nowEpochSeconds, it) }

    return SyncStatusDetails(
        statusState = resolveSyncStatusState(
            hasServer = hasServer,
            syncProgress = syncProgress,
            bleSyncStatus = bleSyncStatus,
            handoffState = handoffState,
            pendingCount = pendingCount,
            relativeServerSync = relativeServerSync
        ),
        connectionModeLabel = resolveConnectionModeLabel(hasServer, handoffState),
        lastWatchSyncLabel = relativeWatchSync,
        lastServerSyncLabel = relativeServerSync,
        pendingCount = pendingCount
    )
}

@Composable
private fun resolveSyncStatusState(
    hasServer: Boolean,
    syncProgress: SyncProgress,
    bleSyncStatus: BleSyncStatus,
    handoffState: BleHandoffState,
    pendingCount: Int,
    relativeServerSync: String?
): SyncStatusState = when {
    bleSyncStatus is BleSyncStatus.Connecting || bleSyncStatus is BleSyncStatus.Syncing ->
        SyncStatusState.SyncingWatch
    syncProgress is SyncProgress.Pushing || syncProgress is SyncProgress.Pulling ->
        SyncStatusState.SyncingServer
    !hasServer -> SyncStatusState.LocalOnly
    pendingCount > 0 && syncProgress is SyncProgress.Error -> SyncStatusState.Offline(pendingCount = pendingCount)
    handoffState is BleHandoffState.AtHome -> SyncStatusState.Home(
        lastSyncedRelative = relativeServerSync ?: stringResource(R.string.sync_time_just_now)
    )
    handoffState is BleHandoffState.AwayOnline -> SyncStatusState.AwayVpn(
        lastSyncedRelative = relativeServerSync.orEmpty()
    )
    else -> SyncStatusState.Offline(pendingCount = pendingCount)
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
private fun formatRelativeTime(nowEpochSeconds: Long, targetEpochSeconds: Long): String {
    val deltaSec = (nowEpochSeconds - targetEpochSeconds).coerceAtLeast(0L)
    val deltaMin = deltaSec / 60L
    return when {
        deltaMin < 1L -> stringResource(R.string.sync_time_just_now)
        deltaMin < 60L -> stringResource(R.string.sync_time_minutes_ago, deltaMin.toInt())
        deltaMin < 1440L -> stringResource(R.string.sync_time_hours_ago, (deltaMin / 60L).toInt())
        else -> stringResource(R.string.sync_time_days_ago, (deltaMin / 1440L).toInt())
    }
}
