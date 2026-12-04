package com.watchcompanion.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.watchcompanion.app.R
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.ui.components.SyncStatusBottomSheet
import com.watchcompanion.app.ui.components.SyncStatusDetails
import com.watchcompanion.app.ui.components.WatchTopBar
import com.watchcompanion.app.ui.onboarding.InitialSyncOverlay
import com.watchcompanion.app.ui.onboarding.LocalProfileSetupScreen
import com.watchcompanion.app.ui.onboarding.OnboardingViewModel
import com.watchcompanion.app.ui.onboarding.ProfileAndWifiScreen
import com.watchcompanion.app.ui.onboarding.ServerSetupScreen
import com.watchcompanion.app.ui.onboarding.WelcomeScreen
import com.watchcompanion.app.ui.screens.LogsPlaceholderScreen
import com.watchcompanion.app.ui.screens.SettingsPlaceholderScreen
import com.watchcompanion.app.ui.screens.TodayPlaceholderScreen
import com.watchcompanion.app.ui.screens.WatchPlaceholderScreen
import com.watchcompanion.app.ui.settings.OpenSourceLicensesScreen
import com.watchcompanion.app.ui.settings.SettingsScreen
import com.watchcompanion.app.ui.settings.SettingsViewModel
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.io.File

/**
 * Root navigation shell hosting Onboarding, the 4 top-level tabs, persistent top bar +
 * [com.watchcompanion.app.ui.components.StatusPill], floating frosted [FloatingNavPill],
 * and [SyncStatusBottomSheet].
 */
@Composable
fun WatchAppShell(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
    container: AppContainer? = null,
    isSetupComplete: Boolean = true,
    syncStatusDetails: SyncStatusDetails = SyncStatusDetails(),
    onSyncNowClick: () -> Unit = {},
    profileInitials: String? = null,
    profileAvatarFile: File? = null,
    enableBackdropBlur: Boolean = true
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val activeTab = TopLevelTab.entries.firstOrNull { tab ->
        currentDestination?.hasRoute(tab.route::class) == true
    } ?: TopLevelTab.TODAY
    val showChrome = TopLevelTab.entries.any { tab ->
        currentDestination?.hasRoute(tab.route::class) == true
    } ||
        (currentDestination == null && isSetupComplete)

    var showSyncSheet by remember { mutableStateOf(false) }
    val hazeState = remember { HazeState() }
    val colors = WatchTheme.colors

    val startDestination: WatchRoute = remember(isSetupComplete) {
        if (isSetupComplete) WatchRoute.Today else WatchRoute.Welcome
    }

    val onboardingViewModel: OnboardingViewModel? = container?.let { deps ->
        viewModel { OnboardingViewModel(deps) }
    }
    val settingsViewModel: SettingsViewModel? = container?.let { deps ->
        viewModel { SettingsViewModel(deps) }
    }

    fun navigateToDashboardClearingOnboarding() {
        navController.navigate(WatchRoute.Today) {
            popUpTo(navController.graph.id) { inclusive = true }
            launchSingleTop = true
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgCanvas)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (enableBackdropBlur) Modifier.hazeSource(state = hazeState) else Modifier)
        ) {
            if (showChrome) {
                WatchTopBar(
                    title = stringResource(activeTab.labelRes),
                    statusState = syncStatusDetails.statusState,
                    onStatusPillClick = { showSyncSheet = true },
                    profileInitials = profileInitials,
                    profileAvatarFile = profileAvatarFile
                )
            }

            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier.weight(1f)
            ) {
                composable<WatchRoute.Today> {
                    TodayPlaceholderScreen()
                }
                composable<WatchRoute.Logs> {
                    LogsPlaceholderScreen()
                }
                composable<WatchRoute.Watch> {
                    WatchPlaceholderScreen()
                }
                composable<WatchRoute.Settings> {
                    if (settingsViewModel != null) {
                        val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
                        SettingsScreen(
                            uiState = settingsState,
                            onSelectThemeMode = settingsViewModel::setThemeMode,
                            onSelectRetentionDays = settingsViewModel::setRetentionDays,
                            onSwitchProfile = settingsViewModel::switchProfile,
                            onUpdateProfileDetails = settingsViewModel::updateActiveProfileDetails,
                            onPickAvatar = settingsViewModel::updateAvatarFromPickedUri,
                            onRemoveAvatar = settingsViewModel::removeAvatar,
                            onTestServerConnection = settingsViewModel::testServerConnection,
                            onClearServerTestResult = settingsViewModel::clearServerTestResult,
                            onSaveServerConfig = settingsViewModel::saveServerConfig,
                            onAddHomeWifiSsid = settingsViewModel::addHomeWifiSsid,
                            onRemoveHomeWifiSsid = settingsViewModel::removeHomeWifiSsid,
                            onSyncWithServer = settingsViewModel::syncNow,
                            onOpenLicensesClick = { navController.navigate(WatchRoute.OpenSourceLicenses) }
                        )
                    } else {
                        SettingsPlaceholderScreen(
                            themeMode = themeMode,
                            onThemeModeChange = onThemeModeChange
                        )
                    }
                }
                composable<WatchRoute.OpenSourceLicenses> {
                    OpenSourceLicensesScreen(
                        onBackClick = { navController.popBackStack() }
                    )
                }
                onboardingRoutes(
                    navController = navController,
                    onboardingViewModel = onboardingViewModel,
                    onCompleteOnboarding = ::navigateToDashboardClearingOnboarding
                )
                composable<WatchRoute.MetricDetail> {
                    Text(text = stringResource(R.string.route_metric_detail))
                }
            }
        }

        if (showChrome) {
            FloatingNavPill(
                selectedTab = activeTab,
                onSelectTab = { tab ->
                    navController.navigate(tab.route) {
                        popUpTo(navController.graph.findStartDestination().id) {
                            saveState = true
                        }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                hazeState = if (enableBackdropBlur) hazeState else null,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }

    if (showSyncSheet) {
        SyncStatusBottomSheet(
            details = syncStatusDetails,
            onDismiss = { showSyncSheet = false },
            onSyncNowClick = {
                onSyncNowClick()
                showSyncSheet = false
            }
        )
    }
}

private fun NavGraphBuilder.onboardingRoutes(
    navController: NavController,
    onboardingViewModel: OnboardingViewModel?,
    onCompleteOnboarding: () -> Unit
) {
    composable<WatchRoute.Welcome> {
        WelcomeScreen(
            onConnectServerClick = { navController.navigate(WatchRoute.ServerSetup) },
            onStartOfflineClick = { navController.navigate(WatchRoute.LocalProfile) }
        )
    }
    composable<WatchRoute.ServerSetup> {
        if (onboardingViewModel != null) {
            val state by onboardingViewModel.uiState.collectAsStateWithLifecycle()
            ServerSetupScreen(
                uiState = state,
                onLocalUrlChange = onboardingViewModel::updateLocalServerUrl,
                onRemoteUrlChange = onboardingViewModel::updateRemoteServerUrl,
                onApiTokenChange = onboardingViewModel::updateApiToken,
                onTestConnection = onboardingViewModel::testConnection,
                onContinueClick = { navController.navigate(WatchRoute.ProfileAndWifi) },
                onBackClick = { navController.popBackStack() }
            )
        } else {
            Text(text = stringResource(R.string.route_server_setup))
        }
    }
    composable<WatchRoute.ProfileAndWifi> {
        if (onboardingViewModel != null) {
            val state by onboardingViewModel.uiState.collectAsStateWithLifecycle()
            ProfileAndWifiScreen(
                uiState = state,
                onSelectProfile = onboardingViewModel::selectServerProfile,
                onCreateNameChange = onboardingViewModel::updateCreateProfileName,
                onCreateUnitSystemChange = onboardingViewModel::updateCreateProfileUnitSystem,
                onCreateProfileOnServer = onboardingViewModel::createProfileOnServer,
                onToggleCurrentWifi = onboardingViewModel::toggleCurrentWifiAsHome,
                onSelectRetentionDays = onboardingViewModel::selectRetentionDays,
                onSyncAndOpenClick = {
                    navController.navigate(WatchRoute.InitialSync)
                    onboardingViewModel.startInitialServerSync(onCompleteOnboarding)
                },
                onBackClick = { navController.popBackStack() }
            )
        } else {
            Text(text = stringResource(R.string.route_profile_wifi))
        }
    }
    composable<WatchRoute.LocalProfile> {
        if (onboardingViewModel != null) {
            val state by onboardingViewModel.uiState.collectAsStateWithLifecycle()
            LocalProfileSetupScreen(
                uiState = state,
                onDisplayNameChange = onboardingViewModel::updateLocalDisplayName,
                onUnitSystemChange = onboardingViewModel::updateLocalUnitSystem,
                onTimezoneChange = onboardingViewModel::updateLocalTimezone,
                onCompleteClick = { onboardingViewModel.completeOfflineOnboarding(onCompleteOnboarding) },
                onBackClick = { navController.popBackStack() }
            )
        } else {
            Text(text = stringResource(R.string.route_local_profile))
        }
    }
    composable<WatchRoute.InitialSync> {
        if (onboardingViewModel != null) {
            val state by onboardingViewModel.uiState.collectAsStateWithLifecycle()
            InitialSyncOverlay(
                profileName = state.selectedProfile?.displayName.orEmpty(),
                retentionDays = state.retentionDays,
                syncProgress = state.syncProgress,
                errorMessage = state.initialSyncError,
                onRetryClick = { onboardingViewModel.startInitialServerSync(onCompleteOnboarding) },
                onContinueOfflineClick = { onboardingViewModel.finishOnboardingDespiteSyncError(onCompleteOnboarding) }
            )
        } else {
            Text(text = stringResource(R.string.route_initial_sync))
        }
    }
}
