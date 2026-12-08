package com.watchcompanion.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.watchcompanion.app.ble.BleSyncResult
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.data.diet.StagedMealPhoto
import com.watchcompanion.app.ui.diet.ShareIntentParser
import com.watchcompanion.app.ui.navigation.WatchAppShell
import com.watchcompanion.app.ui.theme.WatchTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var requestedTabState by mutableStateOf<String?>(null)
    private var stagedSharePhotosState by mutableStateOf<List<StagedMealPhoto>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedTabState = intent?.getStringExtra(EXTRA_INITIAL_TAB)
        enableEdgeToEdge()
        val container = (application as WatchCompanionApp).container
        handleIncomingShareIntent(intent, container)
        setContent {
            WatchCompanionRoot(
                container = container,
                requestedTab = requestedTabState,
                onConsumeRequestedTab = { requestedTabState = null },
                stagedSharePhotos = stagedSharePhotosState,
                onClearStagedSharePhotos = { stagedSharePhotosState = emptyList() }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_INITIAL_TAB)?.let { tab ->
            requestedTabState = tab
        }
        val container = (application as WatchCompanionApp).container
        handleIncomingShareIntent(intent, container)
    }

    private fun handleIncomingShareIntent(incoming: Intent?, container: AppContainer) {
        val uris = ShareIntentParser.extractSharedImageUris(incoming)
        if (uris.isEmpty()) return
        val resolver = contentResolver
        container.applicationScope.launch(container.dispatchers.io) {
            val staged = container.mealPhotoImporter.stageUris(uris, resolver)
            if (staged.isNotEmpty()) {
                stagedSharePhotosState = staged
                requestedTabState = "diet"
            }
        }
    }

    companion object {
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
        const val EXTRA_ACTIVE_SESSION_UUID = "extra_active_session_uuid"
    }
}

@Composable
private fun WatchCompanionRoot(
    container: AppContainer,
    requestedTab: String? = null,
    onConsumeRequestedTab: () -> Unit = {},
    stagedSharePhotos: List<StagedMealPhoto> = emptyList(),
    onClearStagedSharePhotos: () -> Unit = {}
) {
    val prefs by container.preferencesRepository.preferencesFlow
        .collectAsStateWithLifecycle(initialValue = null)
    val profiles by container.database.profileDao().observeProfiles()
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumeSyncJob by remember { mutableStateOf<Job?>(null) }

    // Foreground-only sync lifecycle (AD-005): on ON_RESUME run Server -> Watch BLE -> Server (if updated)
    DisposableEffect(lifecycleOwner, container) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> container.bleHandoffController.startMonitoring()
                Lifecycle.Event.ON_RESUME -> {
                    if (resumeSyncJob?.isActive != true) {
                        resumeSyncJob = container.applicationScope.launch {
                            if (container.preferencesRepository.preferencesFlow.first().onboardingCompleted) {
                                container.syncCoordinator.syncNow()
                                val bleResult = container.watchBleManager.syncWatch(
                                    forceOverride = true,
                                    triggerServerSync = false
                                )
                                if (bleResult is BleSyncResult.Completed && bleResult.updatedRows > 0) {
                                    container.syncCoordinator.syncNow()
                                }
                            }
                        }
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
    val activeAvatarFile = activeProfile?.let { profile ->
        profile.localAvatarPath?.let { container.avatarStorage.getAvatarFile(profile.userId) }
    }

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
            profileInitials = activeProfile?.displayName?.take(2),
            profileAvatarFile = activeAvatarFile,
            requestedTab = requestedTab,
            onConsumeRequestedTab = onConsumeRequestedTab,
            stagedSharePhotos = stagedSharePhotos,
            onClearStagedSharePhotos = onClearStagedSharePhotos
        )
    }
}
