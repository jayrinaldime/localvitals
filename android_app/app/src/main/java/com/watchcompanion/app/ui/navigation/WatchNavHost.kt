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
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.watchcompanion.app.R
import com.watchcompanion.app.ui.components.SyncStatusBottomSheet
import com.watchcompanion.app.ui.components.SyncStatusDetails
import com.watchcompanion.app.ui.components.WatchTopBar
import com.watchcompanion.app.ui.screens.LogsPlaceholderScreen
import com.watchcompanion.app.ui.screens.SettingsPlaceholderScreen
import com.watchcompanion.app.ui.screens.TodayPlaceholderScreen
import com.watchcompanion.app.ui.screens.WatchPlaceholderScreen
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

/**
 * Root navigation shell hosting the 4 top-level tabs, persistent top bar + [com.watchcompanion.app.ui.components.StatusPill],
 * floating frosted [FloatingNavPill], and [SyncStatusBottomSheet].
 */
@Composable
fun WatchAppShell(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
    isSetupComplete: Boolean = true,
    syncStatusDetails: SyncStatusDetails = SyncStatusDetails(),
    onSyncNowClick: () -> Unit = {},
    profileInitials: String? = null,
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
        currentDestination == null

    var showSyncSheet by remember { mutableStateOf(false) }
    val hazeState = remember { HazeState() }
    val colors = WatchTheme.colors

    val startDestination: WatchRoute = if (isSetupComplete) {
        WatchRoute.Today
    } else {
        WatchRoute.Welcome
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
                    profileInitials = profileInitials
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
                    SettingsPlaceholderScreen(
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange
                    )
                }
                // Onboarding & Level-2 routes reserved for Epics 3 & 6
                composable<WatchRoute.Welcome> {
                    Text(text = stringResource(R.string.route_welcome))
                }
                composable<WatchRoute.ServerSetup> {
                    Text(text = stringResource(R.string.route_server_setup))
                }
                composable<WatchRoute.ProfileAndWifi> {
                    Text(text = stringResource(R.string.route_profile_wifi))
                }
                composable<WatchRoute.LocalProfile> {
                    Text(text = stringResource(R.string.route_local_profile))
                }
                composable<WatchRoute.InitialSync> {
                    Text(text = stringResource(R.string.route_initial_sync))
                }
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
