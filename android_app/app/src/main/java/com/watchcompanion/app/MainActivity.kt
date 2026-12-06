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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.ui.navigation.WatchAppShell
import com.watchcompanion.app.ui.theme.WatchTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var requestedTabState by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedTabState = intent?.getStringExtra(EXTRA_INITIAL_TAB)
        enableEdgeToEdge()
        val container = (application as WatchCompanionApp).container
        setContent {
            WatchCompanionRoot(
                container = container,
                requestedTab = requestedTabState,
                onConsumeRequestedTab = { requestedTabState = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_INITIAL_TAB)?.let { tab ->
            requestedTabState = tab
        }
    }

    companion object {
        const val EXTRA_INITIAL_TAB = "extra_initial_tab"
    }
}

@Composable
private fun WatchCompanionRoot(
    container: AppContainer,
    requestedTab: String? = null,
    onConsumeRequestedTab: () -> Unit = {}
) {
    val prefs by container.preferencesRepository.preferencesFlow
        .collectAsStateWithLifecycle(initialValue = null)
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
            onConsumeRequestedTab = onConsumeRequestedTab
        )
    }
}
