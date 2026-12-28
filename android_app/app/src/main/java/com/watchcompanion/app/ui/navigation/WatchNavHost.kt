package com.watchcompanion.app.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import androidx.navigation.toRoute
import com.watchcompanion.app.R
import com.watchcompanion.app.ble.BleSyncResult
import com.watchcompanion.app.ble.BleSyncStatus
import com.watchcompanion.app.ble.LiveMeasurementState
import com.watchcompanion.app.ble.protocol.LiveMetricType
import com.watchcompanion.app.core.AppContainer
import com.watchcompanion.app.data.diet.StagedMealPhoto
import com.watchcompanion.app.data.remote.discovery.LanServerDiscovery
import com.watchcompanion.app.data.sync.SyncProgress
import com.watchcompanion.app.domain.MealSlot
import com.watchcompanion.app.ui.components.WatchTopBar
import com.watchcompanion.app.ui.detail.MetricDetailScreen
import com.watchcompanion.app.ui.detail.MetricDetailViewModel
import com.watchcompanion.app.ui.detail.MetricType
import com.watchcompanion.app.ui.diet.DietScannerScreen
import com.watchcompanion.app.ui.diet.DietScannerViewModel
import com.watchcompanion.app.ui.diet.DietTodayViewModel
import com.watchcompanion.app.ui.diet.FoodPickerScreen
import com.watchcompanion.app.ui.diet.FoodPickerTab
import com.watchcompanion.app.ui.diet.FoodPickerViewModel
import com.watchcompanion.app.ui.diet.ScannerMode
import com.watchcompanion.app.ui.diet.ShareImportSheet
import com.watchcompanion.app.ui.logs.BodyLogsViewModel
import com.watchcompanion.app.ui.logs.BodyScreen
import com.watchcompanion.app.ui.logs.DailyNotesViewModel
import com.watchcompanion.app.ui.logs.DietScreen
import com.watchcompanion.app.ui.logs.DietTodayActions
import com.watchcompanion.app.ui.logs.NotesScreen
import com.watchcompanion.app.ui.logs.TapeCaptureScreen
import com.watchcompanion.app.ui.logs.TapeCaptureViewModel
import com.watchcompanion.app.ui.onboarding.InitialSyncOverlay
import com.watchcompanion.app.ui.onboarding.LocalProfileSetupScreen
import com.watchcompanion.app.ui.onboarding.OnboardingViewModel
import com.watchcompanion.app.ui.onboarding.ProfileAndWifiScreen
import com.watchcompanion.app.ui.onboarding.ServerSetupScreen
import com.watchcompanion.app.ui.onboarding.WelcomeScreen
import com.watchcompanion.app.ui.screens.BodyPlaceholderScreen
import com.watchcompanion.app.ui.screens.DietPlaceholderScreen
import com.watchcompanion.app.ui.screens.NotesPlaceholderScreen
import com.watchcompanion.app.ui.screens.SettingsPlaceholderScreen
import com.watchcompanion.app.ui.screens.TodayPlaceholderScreen
import com.watchcompanion.app.ui.screens.WorkoutPlaceholderScreen
import com.watchcompanion.app.ui.settings.OpenSourceLicensesScreen
import com.watchcompanion.app.ui.settings.SettingsScreen
import com.watchcompanion.app.ui.settings.SettingsViewModel
import com.watchcompanion.app.ui.theme.ThemeMode
import com.watchcompanion.app.ui.theme.WatchTheme
import com.watchcompanion.app.ui.today.TodayActions
import com.watchcompanion.app.ui.today.TodayScreen
import com.watchcompanion.app.ui.today.TodayViewModel
import com.watchcompanion.app.ui.watch.BlePairingSheet
import com.watchcompanion.app.ui.watch.LiveMeasurementBottomSheet
import com.watchcompanion.app.ui.watch.WatchSectionCallbacks
import com.watchcompanion.app.ui.watch.WatchUiState
import com.watchcompanion.app.ui.watch.WatchViewModel
import com.watchcompanion.app.ui.workout.ActiveWorkoutChecklistScreen
import com.watchcompanion.app.ui.workout.ActiveWorkoutViewModel
import com.watchcompanion.app.ui.workout.CardioExecutionScreen
import com.watchcompanion.app.ui.workout.CardioExecutionViewModel
import com.watchcompanion.app.ui.workout.ExerciseManagerSheet
import com.watchcompanion.app.ui.workout.ExerciseManagerViewModel
import com.watchcompanion.app.ui.workout.StrengthExecutionScreen
import com.watchcompanion.app.ui.workout.StrengthExecutionViewModel
import com.watchcompanion.app.ui.workout.WorkoutHomeScreen
import com.watchcompanion.app.ui.workout.WorkoutHomeViewModel
import com.watchcompanion.app.ui.workout.WorkoutPlanBuilderScreen
import com.watchcompanion.app.ui.workout.WorkoutPlanViewModel
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * Root navigation shell hosting Onboarding, the 4 top-level tabs, persistent top bar,
 * and floating frosted [FloatingNavPill].
 */
@Composable
fun WatchAppShell(
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
    container: AppContainer? = null,
    isSetupComplete: Boolean = true,
    profileInitials: String? = null,
    profileAvatarFile: File? = null,
    enableBackdropBlur: Boolean = true,
    requestedTab: String? = null,
    onConsumeRequestedTab: () -> Unit = {},
    stagedSharePhotos: List<StagedMealPhoto> = emptyList(),
    onClearStagedSharePhotos: () -> Unit = {}
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val activeTab = resolveActiveTab(currentDestination)
    val showChrome = shouldShowChrome(currentDestination, isSetupComplete)

    val hazeState = remember { HazeState() }
    val colors = WatchTheme.colors

    val startDestination: WatchRoute = remember(isSetupComplete) {
        if (isSetupComplete) WatchRoute.Today else WatchRoute.Welcome
    }

    val viewModels = rememberShellViewModels(container)
    val watchStateForBadge = viewModels.watch?.uiState?.collectAsStateWithLifecycle()?.value
    val showLowBatteryBadge = shouldShowLowBatteryBadge(watchStateForBadge)

    HandleRequestedTabEffect(
        requestedTab = requestedTab,
        isSetupComplete = isSetupComplete,
        navController = navController,
        onConsumeRequestedTab = onConsumeRequestedTab
    )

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
                    profileInitials = profileInitials,
                    profileAvatarFile = profileAvatarFile,
                    showLowBatteryBadge = showLowBatteryBadge,
                    onProfileClick = {
                        navController.navigate(WatchRoute.Settings) { launchSingleTop = true }
                    }
                )
            }

            NavHost(
                navController = navController,
                startDestination = startDestination,
                modifier = Modifier.weight(1f)
            ) {
                composable<WatchRoute.Today> {
                    TodayTabDestination(
                        todayViewModel = viewModels.today,
                        onOpenMetric = { metric, date ->
                            navController.navigate(WatchRoute.MetricDetail(metric.name, date))
                        },
                        onOpenNotes = { date ->
                            viewModels.dailyNotes?.selectDate(date)
                            navigateToTab(navController, TopLevelTab.NOTES)
                        },
                        onOpenWeightLog = {
                            navigateToTab(navController, TopLevelTab.BODY)
                        },
                        onOpenSettings = {
                            navController.navigate(WatchRoute.Settings) { launchSingleTop = true }
                        }
                    )
                }
                composable<WatchRoute.Workout> {
                    WorkoutTabDestination(
                        workoutHomeViewModel = viewModels.workoutHome,
                        exerciseManagerViewModel = viewModels.exerciseManager,
                        onCreatePlan = { navController.navigate(WatchRoute.WorkoutPlanBuilder(null)) },
                        onEditPlan = { planUuid -> navController.navigate(WatchRoute.WorkoutPlanBuilder(planUuid)) },
                        onOpenActiveSession = { sessionUuid ->
                            navController.navigate(WatchRoute.ActiveWorkoutChecklist(sessionUuid))
                        }
                    )
                }
                composable<WatchRoute.Diet> {
                    DietTabDestination(
                        container = container,
                        dietTodayViewModel = viewModels.dietToday,
                        onOpenFoodPicker = { slot, tab, date ->
                            navController.navigate(
                                WatchRoute.FoodPicker(
                                    mealType = slot.wireValue,
                                    initialTab = tab.name,
                                    localDate = date.toString()
                                )
                            )
                        },
                        onOpenScanner = { slot, mode, date ->
                            navController.navigate(
                                WatchRoute.DietScanner(
                                    mealType = slot.wireValue,
                                    initialMode = mode.name,
                                    localDate = date.toString()
                                )
                            )
                        }
                    )
                }
                composable<WatchRoute.Notes> {
                    NotesTabDestination(
                        container = container,
                        dailyNotesViewModel = viewModels.dailyNotes
                    )
                }
                composable<WatchRoute.Body> {
                    BodyTabDestination(
                        container = container,
                        bodyLogsViewModel = viewModels.bodyLogs,
                        onOpenTapeCapture = { sessionUuid ->
                            navController.navigate(WatchRoute.TapeCapture(sessionUuid))
                        }
                    )
                }
                composable<WatchRoute.TapeCapture> { backStackEntry ->
                    val route = backStackEntry.toRoute<WatchRoute.TapeCapture>()
                    TapeCaptureDestination(
                        container = container,
                        route = route,
                        onBackClick = { navController.popBackStack() }
                    )
                }
                composable<WatchRoute.Settings> {
                    SettingsTabDestination(
                        settingsViewModel = viewModels.settings,
                        watchViewModel = viewModels.watch,
                        themeMode = themeMode,
                        onThemeModeChange = onThemeModeChange,
                        onOpenLicensesClick = { navController.navigate(WatchRoute.OpenSourceLicenses) },
                        onOpenBatteryHistory = {
                            navController.navigate(WatchRoute.MetricDetail(MetricType.BATTERY.name, null))
                        },
                        onBackClick = { navController.popBackStack() },
                        lanServerDiscovery = container?.lanServerDiscovery
                    )
                }
                composable<WatchRoute.OpenSourceLicenses> {
                    OpenSourceLicensesScreen(
                        onBackClick = { navController.popBackStack() }
                    )
                }
                onboardingRoutes(
                    navController = navController,
                    onboardingViewModel = viewModels.onboarding,
                    watchViewModel = viewModels.watch,
                    onCompleteOnboarding = ::navigateToDashboardClearingOnboarding,
                    lanServerDiscovery = container?.lanServerDiscovery
                )
                composable<WatchRoute.MetricDetail> { entry ->
                    val route = entry.toRoute<WatchRoute.MetricDetail>()
                    MetricDetailDestination(
                        container = container,
                        route = route,
                        watchViewModel = viewModels.watch,
                        onBackClick = { navController.popBackStack() }
                    )
                }
                composable<WatchRoute.FoodPicker> { entry ->
                    val route = entry.toRoute<WatchRoute.FoodPicker>()
                    FoodPickerDestination(
                        container = container,
                        route = route,
                        onBackClick = { navController.popBackStack() },
                        onOpenScanner = { slot ->
                            navController.navigate(
                                WatchRoute.DietScanner(
                                    mealType = slot.wireValue,
                                    initialMode = ScannerMode.BARCODE.name,
                                    localDate = route.localDate
                                )
                            )
                        }
                    )
                }
                composable<WatchRoute.DietScanner> { entry ->
                    val route = entry.toRoute<WatchRoute.DietScanner>()
                    DietScannerDestination(
                        container = container,
                        route = route,
                        onBackClick = { navController.popBackStack() },
                        onFallbackToManual = { slot ->
                            navController.popBackStack()
                            navController.navigate(
                                WatchRoute.FoodPicker(
                                    mealType = slot.wireValue,
                                    initialTab = FoodPickerTab.MANUAL.name,
                                    localDate = route.localDate
                                )
                            )
                        }
                    )
                }
                composable<WatchRoute.WorkoutPlanBuilder> { entry ->
                    val route = entry.toRoute<WatchRoute.WorkoutPlanBuilder>()
                    WorkoutPlanBuilderDestination(
                        container = container,
                        route = route,
                        onBackClick = { navController.popBackStack() }
                    )
                }
                composable<WatchRoute.ActiveWorkoutChecklist> { entry ->
                    val route = entry.toRoute<WatchRoute.ActiveWorkoutChecklist>()
                    ActiveWorkoutDestination(
                        container = container,
                        route = route,
                        watchViewModel = viewModels.watch,
                        onOpenItem = { item ->
                            val targetRoute = if (item.itemType == "cardio") {
                                WatchRoute.CardioExecution(route.sessionClientUuid, item.clientUuid)
                            } else {
                                WatchRoute.StrengthExecution(route.sessionClientUuid, item.clientUuid)
                            }
                            navController.navigate(targetRoute)
                        },
                        onBackClick = { navController.popBackStack() }
                    )
                }
                composable<WatchRoute.StrengthExecution> { entry ->
                    val route = entry.toRoute<WatchRoute.StrengthExecution>()
                    StrengthExecutionDestination(
                        container = container,
                        route = route,
                        onBackClick = { navController.popBackStack() }
                    )
                }
                composable<WatchRoute.CardioExecution> { entry ->
                    val route = entry.toRoute<WatchRoute.CardioExecution>()
                    CardioExecutionDestination(
                        container = container,
                        route = route,
                        onBackClick = { navController.popBackStack() }
                    )
                }
            }
        }

        if (showChrome) {
            FloatingNavPill(
                selectedTab = activeTab,
                onSelectTab = { tab -> navigateToTab(navController, tab) },
                hazeState = if (enableBackdropBlur) hazeState else null,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        if (stagedSharePhotos.isNotEmpty() && isSetupComplete && container != null) {
            val activeUserId = viewModels.dietToday?.uiState?.collectAsStateWithLifecycle()?.value?.activeUserId
            ShareImportSheet(
                stagedPhotos = stagedSharePhotos,
                onConfirmSave = { capturedTsUtc, slot ->
                    val uid = activeUserId ?: return@ShareImportSheet
                    container.applicationScope.launch(container.dispatchers.io) {
                        container.mealPhotoImporter.commitStagedPhotos(
                            userId = uid,
                            staged = stagedSharePhotos,
                            capturedTsUtc = capturedTsUtc,
                            mealType = slot.wireValue
                        )
                        container.syncCoordinator.triggerForegroundSync()
                    }
                    onClearStagedSharePhotos()
                },
                onCancel = {
                    container.mealPhotoImporter.cleanupStaged(stagedSharePhotos)
                    onClearStagedSharePhotos()
                }
            )
        }
    }
}

private data class ShellViewModels(
    val onboarding: OnboardingViewModel? = null,
    val settings: SettingsViewModel? = null,
    val dietToday: DietTodayViewModel? = null,
    val dailyNotes: DailyNotesViewModel? = null,
    val bodyLogs: BodyLogsViewModel? = null,
    val watch: WatchViewModel? = null,
    val today: TodayViewModel? = null,
    val workoutHome: WorkoutHomeViewModel? = null,
    val exerciseManager: ExerciseManagerViewModel? = null
)

@Composable
private fun rememberShellViewModels(container: AppContainer?): ShellViewModels {
    if (container == null) return ShellViewModels()
    return ShellViewModels(
        onboarding = viewModel { OnboardingViewModel(container) },
        settings = viewModel { SettingsViewModel(container) },
        dietToday = viewModel { DietTodayViewModel(container) },
        dailyNotes = viewModel { DailyNotesViewModel(container) },
        bodyLogs = viewModel { BodyLogsViewModel(container) },
        watch = viewModel { WatchViewModel(container) },
        today = viewModel { TodayViewModel(container) },
        workoutHome = viewModel { WorkoutHomeViewModel(container) },
        exerciseManager = viewModel { ExerciseManagerViewModel(container) }
    )
}

private fun shouldShowLowBatteryBadge(watchState: WatchUiState?): Boolean {
    if (watchState == null || !watchState.isWatchPaired || !watchState.lowBatteryAlertEnabled) {
        return false
    }
    val battery = watchState.latestBattery ?: return false
    return !battery.isCharging && battery.levelPct <= watchState.lowBatteryThresholdPct
}

@Composable
private fun HandleRequestedTabEffect(
    requestedTab: String?,
    isSetupComplete: Boolean,
    navController: NavController,
    onConsumeRequestedTab: () -> Unit
) {
    val latestConsumeTab by rememberUpdatedState(onConsumeRequestedTab)
    LaunchedEffect(requestedTab, isSetupComplete) {
        if (!isSetupComplete || requestedTab == null) return@LaunchedEffect
        when (requestedTab) {
            "settings", "watch" -> navController.navigate(WatchRoute.Settings) { launchSingleTop = true }
            "workout" -> navigateToTab(navController, TopLevelTab.WORKOUT)
            "diet" -> navigateToTab(navController, TopLevelTab.DIET)
        }
        latestConsumeTab()
    }
}

private fun navigateToTab(navController: NavController, tab: TopLevelTab) {
    navController.navigate(tab.route) {
        popUpTo(navController.graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun TodayTabDestination(
    todayViewModel: TodayViewModel?,
    onOpenMetric: (MetricType, String) -> Unit,
    onOpenNotes: (LocalDate) -> Unit,
    onOpenWeightLog: () -> Unit,
    onOpenSettings: () -> Unit
) {
    if (todayViewModel == null) {
        TodayPlaceholderScreen()
        return
    }
    val state by todayViewModel.uiState.collectAsStateWithLifecycle()
    TodayScreen(
        uiState = state,
        actions = TodayActions(
            onStepDate = todayViewModel::stepDate,
            onSelectDate = todayViewModel::selectDate,
            onJumpToToday = todayViewModel::jumpToToday,
            onRefresh = todayViewModel::refresh,
            onOpenMetric = onOpenMetric,
            onLogWeight = onOpenWeightLog,
            onOpenNotes = { onOpenNotes(state.selectedDate) },
            onPairWatch = onOpenSettings,
            onConnectServer = onOpenSettings
        )
    )
}

@Composable
private fun MetricDetailDestination(
    container: AppContainer?,
    route: WatchRoute.MetricDetail,
    watchViewModel: WatchViewModel?,
    onBackClick: () -> Unit,
    vm: MetricDetailViewModel? = container?.let {
        viewModel(key = "metric_${route.metricType}_${route.initialDate}") {
            MetricDetailViewModel(
                it,
                MetricType.fromRoute(route.metricType),
                route.initialDate?.let { d -> LocalDate.parse(d) }
            )
        }
    }
) {
    if (vm == null) {
        Text(text = stringResource(R.string.route_metric_detail))
        return
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val watchState = watchViewModel?.uiState?.collectAsStateWithLifecycle()?.value
    val isBleBusy = watchState != null &&
        (
            watchState.isActionBusy ||
                watchState.bleSyncStatus is BleSyncStatus.Connecting ||
                watchState.bleSyncStatus is BleSyncStatus.Syncing
            )
    MetricDetailScreen(
        uiState = state,
        onBackClick = onBackClick,
        onSelectRange = vm::selectRange,
        onStepDate = vm::stepDate,
        onSelectDate = vm::selectDate,
        isWatchPaired = watchState?.isWatchPaired == true,
        isBleBusy = isBleBusy,
        onStartLiveMeasurement = { metric -> watchViewModel?.startLiveMeasurement(metric) },
        onBlePermissionDeny = { watchViewModel?.onBlePermissionDenied() }
    )
    val activeLive = watchState?.activeLiveMetric
    if (activeLive != null && watchViewModel != null) {
        LiveMeasurementBottomSheet(
            metricType = activeLive,
            liveState = watchState.liveMeasurementState,
            onStop = watchViewModel::stopLiveMeasurement,
            onDismiss = watchViewModel::stopLiveMeasurement
        )
    }
}

private fun resolveActiveTab(destination: androidx.navigation.NavDestination?): TopLevelTab =
    TopLevelTab.entries.firstOrNull { tab ->
        destination?.hasRoute(tab.route::class) == true
    } ?: TopLevelTab.TODAY

private fun shouldShowChrome(destination: androidx.navigation.NavDestination?, isSetupComplete: Boolean): Boolean =
    TopLevelTab.entries.any { tab ->
        destination?.hasRoute(tab.route::class) == true
    } ||
        (destination == null && isSetupComplete)

@Composable
private fun SettingsTabDestination(
    settingsViewModel: SettingsViewModel?,
    watchViewModel: WatchViewModel?,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    onOpenLicensesClick: () -> Unit,
    onOpenBatteryHistory: () -> Unit,
    onBackClick: () -> Unit,
    lanServerDiscovery: LanServerDiscovery? = null
) {
    if (settingsViewModel == null) {
        SettingsPlaceholderScreen(
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            onBackClick = onBackClick
        )
        return
    }
    val settingsState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val watchState = watchViewModel?.uiState?.collectAsStateWithLifecycle()?.value ?: WatchUiState()
    val watchCallbacks = if (watchViewModel != null) {
        WatchSectionCallbacks(
            onOpenPairingSheet = watchViewModel::openPairingSheet,
            onDismissPairingSheet = watchViewModel::dismissPairingSheet,
            onStartBleScan = watchViewModel::startBleScan,
            onStopBleScan = watchViewModel::stopBleScan,
            onBlePermissionDeny = watchViewModel::onBlePermissionDenied,
            onPairWatch = watchViewModel::pairScannedWatch,
            onPairHelioWatch = watchViewModel::pairHelioWatch,
            onClearHelioAuthError = watchViewModel::clearHelioAuthError,
            onOpenUpdateAuthKeySheet = watchViewModel::openUpdateAuthKeySheet,
            onDismissUpdateAuthKeySheet = watchViewModel::dismissUpdateAuthKeySheet,
            onSaveHelioAuthKey = watchViewModel::updateHelioAuthKey,
            onUpdateHelioConfig = watchViewModel::updateHelioConfig,
            onSetSyncIntervalMinutes = watchViewModel::setSyncIntervalMinutes,
            onOpenAlarmsSheet = watchViewModel::openAlarmsSheet,
            onDismissAlarmsSheet = watchViewModel::dismissAlarmsSheet,
            onAddAlarm = watchViewModel::addAlarm,
            onToggleAlarm = watchViewModel::toggleAlarm,
            onDeleteAlarm = watchViewModel::deleteAlarm,
            onFindWatch = watchViewModel::findWatch,
            onUpdateHrConfig = watchViewModel::updateHrConfig,
            onUpdateSimpleConfig = watchViewModel::updateSimpleSensorConfig,
            onDismissFeedback = watchViewModel::dismissFeedback,
            onToggleLowBatteryAlert = watchViewModel::setLowBatteryAlertEnabled,
            onSetLowBatteryThresholdPct = watchViewModel::setLowBatteryThresholdPct,
            onOpenBatteryHistory = onOpenBatteryHistory
        )
    } else {
        WatchSectionCallbacks(onOpenBatteryHistory = onOpenBatteryHistory)
    }
    SettingsScreen(
        uiState = settingsState,
        onSelectThemeMode = settingsViewModel::setThemeMode,
        onSelectRetentionDays = settingsViewModel::setRetentionDays,
        onSwitchProfile = settingsViewModel::switchProfile,
        onUpdateProfileDetails = { name, units, tz, by, sx ->
            settingsViewModel.updateActiveProfileDetails(name, units, tz, by, sx)
        },
        onUpdateProfileDetailsWithUnits = settingsViewModel::updateActiveProfileDetails,
        onCreateProfile = { name, units, tz, by, sx, cb ->
            settingsViewModel.createProfile(name, units, tz, by, sx, onSuccess = cb)
        },
        onCreateProfileWithUnits = settingsViewModel::createProfile,
        onRefreshProfiles = settingsViewModel::refreshProfiles,
        onLinkOfflineProfile = settingsViewModel::linkOfflineProfileToServer,
        onClearProfileActionError = settingsViewModel::clearProfileActionError,
        onPickAvatar = settingsViewModel::updateAvatarFromPickedUri,
        onRemoveAvatar = settingsViewModel::removeAvatar,
        onTestServerConnection = settingsViewModel::testServerConnection,
        onClearServerTestResult = settingsViewModel::clearServerTestResult,
        onSaveServerConfig = settingsViewModel::saveServerConfig,
        onAddHomeWifiSsid = settingsViewModel::addHomeWifiSsid,
        onRemoveHomeWifiSsid = settingsViewModel::removeHomeWifiSsid,
        onRefreshCurrentWifi = settingsViewModel::refreshCurrentWifiSsid,
        onOpenLicensesClick = onOpenLicensesClick,
        onToggleOpenFoodFacts = settingsViewModel::setOpenFoodFactsEnabled,
        onRefreshScales = settingsViewModel::refreshScales,
        onSyncScaleNow = settingsViewModel::syncScaleNow,
        onToggleTapeHapticChime = settingsViewModel::setTapeHapticChimeEnabled,
        onSelectTapeOfflinePolicy = settingsViewModel::setTapeOfflinePolicy,
        onSaveCustomTapeParts = settingsViewModel::saveCustomTapeParts,
        onBackClick = onBackClick,
        watchUiState = watchState,
        watchCallbacks = watchCallbacks,
        lanServerDiscovery = lanServerDiscovery
    )
}

@Composable
private fun rememberBleFirstRefreshState(container: AppContainer): Pair<Boolean, () -> Unit> {
    val syncProgress by container.syncCoordinator.syncProgress.collectAsStateWithLifecycle()
    val bleSyncStatus by container.watchBleManager.bleSyncStatus.collectAsStateWithLifecycle()
    var localRefreshing by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val isRefreshing = localRefreshing ||
        syncProgress is SyncProgress.Pushing ||
        syncProgress is SyncProgress.Pulling ||
        bleSyncStatus is BleSyncStatus.Connecting ||
        bleSyncStatus is BleSyncStatus.Syncing
    val triggerRefresh: () -> Unit = {
        if (!localRefreshing) {
            coroutineScope.launch {
                localRefreshing = true
                try {
                    val bleResult = container.watchBleManager.syncWatch(forceOverride = true)
                    if (bleResult !is BleSyncResult.Completed) {
                        container.syncCoordinator.syncNow()
                    }
                } finally {
                    localRefreshing = false
                }
            }
        }
    }
    return isRefreshing to triggerRefresh
}

@Composable
private fun DietTabDestination(
    container: AppContainer?,
    dietTodayViewModel: DietTodayViewModel?,
    onOpenFoodPicker: (MealSlot, FoodPickerTab, LocalDate) -> Unit,
    onOpenScanner: (MealSlot, ScannerMode, LocalDate) -> Unit
) {
    if (container == null || dietTodayViewModel == null) {
        DietPlaceholderScreen()
        return
    }
    val dietState by dietTodayViewModel.uiState.collectAsStateWithLifecycle()
    val (isRefreshing, onRefresh) = rememberBleFirstRefreshState(container)
    DietScreen(
        dietState = dietState,
        dietActions = DietTodayActions(
            onStepDate = dietTodayViewModel::stepDate,
            onSelectDate = dietTodayViewModel::selectDate,
            onToggleEatback = dietTodayViewModel::toggleWorkoutEatback,
            onAddWater = { dietTodayViewModel.addWater() },
            onCopyYesterday = dietTodayViewModel::copyYesterdayMeal,
            onOpenFoodPicker = { slot, tab -> onOpenFoodPicker(slot, tab, dietState.selectedDate) },
            onOpenScanner = { slot, mode -> onOpenScanner(slot, mode, dietState.selectedDate) },
            onUpdateMealEntry = dietTodayViewModel::updateMealEntry,
            onDeleteMealEntry = dietTodayViewModel::deleteMealEntry,
            onSaveMealAsCombo = dietTodayViewModel::saveMealAsCombo,
            onUpdatePendingGroupSlot = dietTodayViewModel::updatePendingGroupSlot,
            onUpdatePendingGroupTime = dietTodayViewModel::updatePendingGroupTime,
            onDiscardMealPhoto = dietTodayViewModel::discardMealPhoto,
            photoFileFor = dietTodayViewModel::photoFileFor,
            onSaveNutritionGoal = dietTodayViewModel::saveNutritionGoal
        ),
        isRefreshing = isRefreshing,
        onRefresh = onRefresh
    )
}

@Composable
private fun NotesTabDestination(container: AppContainer?, dailyNotesViewModel: DailyNotesViewModel?) {
    if (container == null || dailyNotesViewModel == null) {
        NotesPlaceholderScreen()
        return
    }
    val notesState by dailyNotesViewModel.uiState.collectAsStateWithLifecycle()
    val (isRefreshing, onRefresh) = rememberBleFirstRefreshState(container)
    NotesScreen(
        notesState = notesState,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        onStepNoteDate = dailyNotesViewModel::stepDate,
        onSelectNoteDate = dailyNotesViewModel::selectDate,
        onSetBedtime = dailyNotesViewModel::setBedtime,
        onSetWakeTime = dailyNotesViewModel::setWakeTime,
        onClearSleepTimes = dailyNotesViewModel::clearSleepTimes,
        onToggleSleepQuality = dailyNotesViewModel::toggleSleepQuality,
        onSetHadNap = dailyNotesViewModel::setHadNap,
        onAddNapWindow = { dailyNotesViewModel.addNapWindow() },
        onUpdateNapWindow = { idx, start, end -> dailyNotesViewModel.updateNapWindow(idx, start, end) },
        onRemoveNapWindow = dailyNotesViewModel::removeNapWindow,
        onToggleTag = dailyNotesViewModel::toggleTag,
        onAddCustomTag = dailyNotesViewModel::addCustomTag,
        onNotesTextChange = dailyNotesViewModel::updateNotesText,
        onReloadRemoteNote = dailyNotesViewModel::reloadFromPersisted,
        onSaveNote = dailyNotesViewModel::saveNote,
        onDeleteNote = dailyNotesViewModel::deleteNote
    )
}

@Composable
private fun BodyTabDestination(
    container: AppContainer?,
    bodyLogsViewModel: BodyLogsViewModel?,
    onOpenTapeCapture: (String?) -> Unit = {}
) {
    if (container == null || bodyLogsViewModel == null) {
        BodyPlaceholderScreen()
        return
    }
    val bodyState by bodyLogsViewModel.uiState.collectAsStateWithLifecycle()
    val (isRefreshing, onRefresh) = rememberBleFirstRefreshState(container)
    BodyScreen(
        bodyState = bodyState,
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        onSelectBodyFilter = bodyLogsViewModel::setFilter,
        onSaveWeight = bodyLogsViewModel::saveWeight,
        onDeleteWeight = bodyLogsViewModel::deleteWeight,
        onSaveHeightMetric = bodyLogsViewModel::saveHeightMetric,
        onSaveHeightImperial = bodyLogsViewModel::saveHeightImperial,
        onDeleteHeight = bodyLogsViewModel::deleteHeight,
        onUpdateScaleNotes = bodyLogsViewModel::updateScaleNotes,
        onOpenTapeCapture = onOpenTapeCapture,
        onDeleteTapeSession = bodyLogsViewModel::deleteTapeSession
    )
}

@Composable
private fun TapeCaptureDestination(
    container: AppContainer?,
    route: WatchRoute.TapeCapture,
    onBackClick: () -> Unit,
    vm: TapeCaptureViewModel? = container?.let {
        viewModel(
            key = "tape_capture_${route.sessionClientUuid ?: "new"}"
        ) {
            TapeCaptureViewModel(it, route.sessionClientUuid)
        }
    }
) {
    if (vm == null) {
        onBackClick()
        return
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    TapeCaptureScreen(
        uiState = state,
        effects = vm.effects,
        onStartBle = vm::startBleCapture,
        onStopBle = vm::stopBleCapture,
        onSelectPart = vm::selectPart,
        onUpdateManualDialCm = vm::updateManualDialCm,
        onLockReading = vm::lockCurrentReading,
        onSaveSession = vm::saveSession,
        onSelectPreset = vm::selectPreset,
        onSavePreset = vm::savePreset,
        onDeletePreset = vm::deletePreset,
        onBackClick = onBackClick,
        onImportOffline = vm::importOfflineRecords,
        onDiscardOffline = vm::discardOfflineRecords
    )
}

@Composable
private fun FoodPickerDestination(
    container: AppContainer?,
    route: WatchRoute.FoodPicker,
    onBackClick: () -> Unit,
    onOpenScanner: (MealSlot) -> Unit = {},
    vm: FoodPickerViewModel? = container?.let {
        val initialSlot = MealSlot.fromWire(route.mealType)
        val initialTab = FoodPickerTab.entries.firstOrNull { tab -> tab.name == route.initialTab }
            ?: FoodPickerTab.SMART
        val initialDate = runCatching { LocalDate.parse(route.localDate) }.getOrElse { LocalDate.now() }
        viewModel(key = "food_picker_${route.localDate}_${route.mealType}_${route.initialTab}") {
            FoodPickerViewModel(it, initialDate, initialSlot, initialTab)
        }
    }
) {
    if (vm == null) {
        onBackClick()
        return
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    FoodPickerScreen(
        uiState = state,
        onBackClick = onBackClick,
        onSelectSlot = vm::setMealSlot,
        onSelectTab = vm::setTab,
        onSearchQueryChange = vm::setSearchQuery,
        onToggleFavoritesOnly = vm::toggleFavoritesOnly,
        onSetMultiplier = vm::setFoodMultiplier,
        onSetCustomGrams = vm::setFoodCustomGrams,
        onToggleFavorite = vm::toggleFavorite,
        onLogFoodItem = { item -> vm.logFoodItem(item) },
        onLogCombo = { combo -> vm.logCombo(combo) },
        onSaveCombo = vm::saveCombo,
        onDeleteCombo = vm::deleteCombo,
        onLogManual = { name, label, grams, kcal, p, c, f, fib, sug, sod, alc, save, source ->
            vm.logManualEntry(name, label, grams, kcal, p, c, f, fib, sug, sod, alc, save, source)
        },
        onOpenScanner = onOpenScanner
    )
}

@Composable
private fun DietScannerDestination(
    container: AppContainer?,
    route: WatchRoute.DietScanner,
    onBackClick: () -> Unit,
    onFallbackToManual: (MealSlot) -> Unit,
    vm: DietScannerViewModel? = container?.let {
        val initialSlot = MealSlot.fromWire(route.mealType)
        val initialMode = ScannerMode.entries.firstOrNull { mode -> mode.name == route.initialMode }
            ?: ScannerMode.BARCODE
        val initialDate = runCatching { LocalDate.parse(route.localDate) }.getOrElse { LocalDate.now() }
        viewModel(key = "diet_scanner_${route.localDate}_${route.mealType}_${route.initialMode}") {
            DietScannerViewModel(it, initialDate, initialSlot, initialMode)
        }
    }
) {
    if (vm == null) {
        onBackClick()
        return
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    DietScannerScreen(
        uiState = state,
        onBackClick = onBackClick,
        onSelectSlot = vm::selectSlot,
        onToggleTorch = vm::toggleTorch,
        onBarcodeDetect = vm::onBarcodeDetected,
        onSwitchToLabelOcrWithBarcode = vm::switchToLabelOcrWithBarcode,
        onSetRunningOcr = vm::setRunningOcr,
        onUnifiedCapture = vm::onUnifiedPhotoCaptured,
        onGalleryImagesPick = vm::onGalleryImagesPicked,
        onSaveToPendingInstead = vm::saveCurrentPhotoToPending,
        onSelectLocalPhotoMatch = vm::selectLocalPhotoMatch,
        onRequestVlmEstimate = vm::requestVlmEstimate,
        onUpdateDraft = vm::updateConfirmationDraft,
        onConfirmAndLog = { vm.confirmAndLog(onLogged = onBackClick) },
        onResetScanner = vm::resetScanner,
        onFallbackToManual = { onFallbackToManual(state.selectedSlot) }
    )
}

private fun NavGraphBuilder.onboardingRoutes(
    navController: NavController,
    onboardingViewModel: OnboardingViewModel?,
    watchViewModel: WatchViewModel?,
    onCompleteOnboarding: () -> Unit,
    lanServerDiscovery: LanServerDiscovery? = null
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
                onBackClick = { navController.popBackStack() },
                lanServerDiscovery = lanServerDiscovery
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
                onRefreshCurrentWifi = onboardingViewModel::refreshCurrentWifiSsid,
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
        LocalProfileDestination(
            onboardingViewModel = onboardingViewModel,
            watchViewModel = watchViewModel,
            onCompleteOnboarding = onCompleteOnboarding,
            onBackClick = { navController.popBackStack() }
        )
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

@Composable
private fun LocalProfileDestination(
    onboardingViewModel: OnboardingViewModel?,
    watchViewModel: WatchViewModel?,
    onCompleteOnboarding: () -> Unit,
    onBackClick: () -> Unit
) {
    if (onboardingViewModel == null) {
        Text(text = stringResource(R.string.route_local_profile))
        return
    }
    val state by onboardingViewModel.uiState.collectAsStateWithLifecycle()
    val watchState = watchViewModel?.uiState?.collectAsStateWithLifecycle()?.value
    LocalProfileSetupScreen(
        uiState = state,
        onDisplayNameChange = onboardingViewModel::updateLocalDisplayName,
        onUnitSystemChange = onboardingViewModel::updateLocalUnitSystem,
        onTimezoneChange = onboardingViewModel::updateLocalTimezone,
        onCompleteClick = { onboardingViewModel.completeOfflineOnboarding(onCompleteOnboarding) },
        onBackClick = onBackClick,
        pairedWatchName = watchState?.pairedWatch?.let { it.name ?: it.deviceMac },
        onPairWatchClick = watchViewModel?.let { vm -> { vm.openPairingSheet() } }
    )
    if (watchViewModel != null && watchState?.showPairingSheet == true) {
        BlePairingSheet(
            isScanning = watchState.isScanning,
            scanResults = watchState.scanResults,
            scanError = watchState.scanError,
            permissionDenied = watchState.blePermissionDenied,
            onStartScan = watchViewModel::startBleScan,
            onStopScan = watchViewModel::stopBleScan,
            onPermissionDeny = watchViewModel::onBlePermissionDenied,
            onPairWatch = watchViewModel::pairScannedWatch,
            onDismiss = watchViewModel::dismissPairingSheet
        )
    }
}

@Composable
private fun WorkoutTabDestination(
    workoutHomeViewModel: WorkoutHomeViewModel?,
    exerciseManagerViewModel: ExerciseManagerViewModel?,
    onCreatePlan: () -> Unit,
    onEditPlan: (String) -> Unit,
    onOpenActiveSession: (String) -> Unit
) {
    if (workoutHomeViewModel == null) {
        WorkoutPlaceholderScreen()
        return
    }
    val state by workoutHomeViewModel.uiState.collectAsStateWithLifecycle()
    var showExerciseManager by remember { mutableStateOf(false) }

    WorkoutHomeScreen(
        uiState = state,
        onSelectDate = workoutHomeViewModel::selectDate,
        onStepDate = workoutHomeViewModel::stepDate,
        onDismissNudge = workoutHomeViewModel::dismissReadinessNudge,
        onToggleEditSplit = workoutHomeViewModel::toggleEditSplitMode,
        onAssignWeeklyPlan = workoutHomeViewModel::assignWeeklyPlan,
        onAssignDateOverride = workoutHomeViewModel::assignDateOverride,
        onClearDateOverride = workoutHomeViewModel::clearDateOverride,
        onStartScheduledWorkout = { planUuid ->
            workoutHomeViewModel.startScheduledWorkout(planUuid, onOpenActiveSession)
        },
        onStartQuickWorkout = { type, title ->
            workoutHomeViewModel.startQuickWorkout(type, title, onOpenActiveSession)
        },
        onResumeSession = onOpenActiveSession,
        onOpenExerciseManager = {
            exerciseManagerViewModel?.clearSeedFeedback()
            showExerciseManager = true
        },
        onCreatePlan = onCreatePlan,
        onEditPlan = onEditPlan
    )

    if (showExerciseManager && exerciseManagerViewModel != null) {
        val exState by exerciseManagerViewModel.uiState.collectAsStateWithLifecycle()
        ExerciseManagerSheet(
            uiState = exState,
            onSearchChange = exerciseManagerViewModel::updateSearch,
            onSelectMuscleFilter = exerciseManagerViewModel::selectMuscleFilter,
            onToggleArchivedVisibility = exerciseManagerViewModel::toggleShowArchived,
            onImportBeginnerCatalog = exerciseManagerViewModel::importBeginnerCatalog,
            onSaveExercise = { input -> exerciseManagerViewModel.saveExercise(input) },
            onToggleArchive = exerciseManagerViewModel::toggleArchive,
            onDeleteExercise = exerciseManagerViewModel::deleteExercise,
            onDismiss = { showExerciseManager = false }
        )
    }
}

@Composable
private fun WorkoutPlanBuilderDestination(
    container: AppContainer?,
    route: WatchRoute.WorkoutPlanBuilder,
    onBackClick: () -> Unit,
    vm: WorkoutPlanViewModel? = container?.let {
        viewModel(key = "workout_plan_${route.planClientUuid ?: "new"}") {
            WorkoutPlanViewModel(it, route.planClientUuid)
        }
    }
) {
    if (vm == null) {
        onBackClick()
        return
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    WorkoutPlanBuilderScreen(
        uiState = state,
        onBackClick = onBackClick,
        onNameChange = vm::updateName,
        onWorkoutTypeChange = vm::updateWorkoutType,
        onGoalChange = vm::updateGoal,
        onGoalDescriptionChange = vm::updateGoalDescription,
        onShowExercisePicker = vm::setShowExercisePicker,
        onAddExercise = vm::addExercise,
        onUpdateItem = vm::updateItem,
        onMoveItemUp = vm::moveItemUp,
        onMoveItemDown = vm::moveItemDown,
        onRemoveItem = vm::removeItem,
        onSavePlan = { vm.savePlan(onSaved = onBackClick) },
        onDeletePlan = { vm.deletePlan(onDeleted = onBackClick) }
    )
}

@Composable
private fun ActiveWorkoutDestination(
    container: AppContainer?,
    route: WatchRoute.ActiveWorkoutChecklist,
    watchViewModel: WatchViewModel?,
    onOpenItem: (com.watchcompanion.app.data.local.entity.WorkoutSessionItemEntity) -> Unit,
    onBackClick: () -> Unit,
    vm: ActiveWorkoutViewModel? = container?.let {
        viewModel(key = "active_workout_${route.sessionClientUuid}") {
            ActiveWorkoutViewModel(it, route.sessionClientUuid)
        }
    }
) {
    if (vm == null) {
        onBackClick()
        return
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val bleWorkoutState = container?.workoutBleSessionController?.state?.collectAsStateWithLifecycle()?.value
    val liveState = watchViewModel?.uiState?.collectAsStateWithLifecycle()?.value?.liveMeasurementState
    val liveBpm = bleWorkoutState?.bpm
        ?: (liveState as? LiveMeasurementState.Reading)
            ?.takeIf { it.metricType == LiveMetricType.HR }
            ?.value
    ActiveWorkoutChecklistScreen(
        uiState = state,
        liveWatchBpm = liveBpm,
        onBackClick = onBackClick,
        onSelectItem = { item -> vm.selectItem(item, onReady = onOpenItem) },
        onCompleteItem = vm::markItemCompleted,
        onSkipItem = vm::skipItem,
        onReopenItem = vm::reopenItem,
        onShowAddExercise = vm::setShowAddExerciseSheet,
        onAddAdHocExercise = vm::addAdHocExercise,
        onCaloriesInputChange = vm::updateCaloriesInput,
        onFinishSession = { vm.finishSession(onFinished = onBackClick) }
    )
}

@Composable
private fun StrengthExecutionDestination(
    container: AppContainer?,
    route: WatchRoute.StrengthExecution,
    onBackClick: () -> Unit,
    haptics: androidx.compose.ui.hapticfeedback.HapticFeedback = LocalHapticFeedback.current,
    vm: StrengthExecutionViewModel? = container?.let {
        viewModel(key = "strength_exec_${route.sessionClientUuid}_${route.sessionItemClientUuid}") {
            StrengthExecutionViewModel(
                container = it,
                sessionClientUuid = route.sessionClientUuid,
                sessionItemClientUuid = route.sessionItemClientUuid,
                onRestTimerComplete = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
            )
        }
    }
) {
    if (container == null || vm == null) {
        onBackClick()
        return
    }
    val state by vm.uiState.collectAsStateWithLifecycle()
    val bleWorkoutState by container.workoutBleSessionController.state.collectAsStateWithLifecycle()

    StrengthExecutionScreen(
        uiState = state,
        liveWatchBpm = bleWorkoutState.bpm,
        onBackClick = onBackClick,
        onCycleSetType = vm::cycleSetType,
        onStepSetWeight = vm::stepSetWeight,
        onUpdateSetWeightDisplay = vm::updateSetWeightDisplay,
        onStepSetReps = vm::stepSetReps,
        onUpdateSetReps = vm::updateSetReps,
        onStepSetDuration = vm::stepSetDuration,
        onToggleTimedMode = vm::toggleTimedMode,
        onUpdateSetRpe = vm::updateSetRpe,
        onUpdateSetNotes = vm::updateSetNotes,
        onToggleSetComplete = vm::toggleSetCompleted,
        onDeleteSet = vm::deleteSet,
        onAddSet = vm::addSet,
        onAddRest30s = { vm.addRestSeconds() },
        onSkipRest = vm::skipRestTimer,
        onMarkFinish = { vm.markExerciseFinished(onFinished = onBackClick) }
    )
}

@Composable
private fun CardioExecutionDestination(
    container: AppContainer?,
    route: WatchRoute.CardioExecution,
    onBackClick: () -> Unit,
    haptics: androidx.compose.ui.hapticfeedback.HapticFeedback = LocalHapticFeedback.current,
    vm: CardioExecutionViewModel? = container?.let {
        viewModel(key = "cardio_exec_${route.sessionClientUuid}_${route.sessionItemClientUuid}") {
            CardioExecutionViewModel(
                container = it,
                sessionClientUuid = route.sessionClientUuid,
                sessionItemClientUuid = route.sessionItemClientUuid,
                onDriftAlert = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
            )
        }
    }
) {
    if (vm == null) {
        onBackClick()
        return
    }
    val state by vm.uiState.collectAsStateWithLifecycle()

    CardioExecutionScreen(
        uiState = state,
        onBackClick = onBackClick,
        onStartLiveHr = vm::startLiveHr,
        onTogglePauseResume = vm::togglePauseResume,
        onSelectTargetZone = vm::setTargetHrZone,
        onToggleDriftAlerts = vm::setDriftAlertsEnabled,
        onSelectCaloriesSource = vm::selectCaloriesSource,
        onCaloriesInputChange = vm::updateCaloriesInput,
        onStepCalories = vm::stepCalories,
        onDistanceInputChange = vm::updateDistanceInput,
        onAvgSpeedInputChange = vm::updateAvgSpeedInput,
        onAvgInclineInputChange = vm::updateAvgInclineInput,
        onFinishAndSave = { vm.finishAndSave(onFinished = onBackClick) }
    )
}
