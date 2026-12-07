package com.watchcompanion.app.ui.navigation

import androidx.annotation.StringRes
import com.watchcompanion.app.R
import kotlinx.serialization.Serializable

/**
 * Type-safe Navigation Compose routes covering onboarding, the 4 top-level tabs,
 * and Level-2 metric detail screens.
 */
sealed interface WatchRoute {
    // Onboarding flow (wired in Epic 3)
    @Serializable
    data object Welcome : WatchRoute

    @Serializable
    data object ServerSetup : WatchRoute

    @Serializable
    data object ProfileAndWifi : WatchRoute

    @Serializable
    data object LocalProfile : WatchRoute

    @Serializable
    data object InitialSync : WatchRoute

    // 5 Top-Level Tabs
    @Serializable
    data object Today : WatchRoute

    @Serializable
    data object Workout : WatchRoute

    @Serializable
    data object Logs : WatchRoute

    @Serializable
    data object Watch : WatchRoute

    @Serializable
    data object Settings : WatchRoute

    // Settings detail routes (wired in Epic 3)
    @Serializable
    data object OpenSourceLicenses : WatchRoute

    // Level-2 Metric Detail Screen (wired in Epic 6)
    @Serializable
    data class MetricDetail(val metricType: String, val initialDate: String? = null) : WatchRoute

    // Diet Smart Food Picker (wired in Epic 9)
    @Serializable
    data class FoodPicker(val mealType: String, val initialTab: String, val localDate: String) : WatchRoute

    // Diet CameraX Scanner (wired in Epic 10)
    @Serializable
    data class DietScanner(val mealType: String, val initialMode: String, val localDate: String) : WatchRoute

    // Workout Plan Builder & Active Checklist (wired in Epic 13)
    @Serializable
    data class WorkoutPlanBuilder(val planClientUuid: String? = null) : WatchRoute

    @Serializable
    data class ActiveWorkoutChecklist(val sessionClientUuid: String) : WatchRoute

    // Strength & Cardio Workout Execution (wired in Epic 14)
    @Serializable
    data class StrengthExecution(val sessionClientUuid: String, val sessionItemClientUuid: String) : WatchRoute

    @Serializable
    data class CardioExecution(val sessionClientUuid: String, val sessionItemClientUuid: String) : WatchRoute
}

enum class TopLevelTab(val route: WatchRoute, @StringRes val labelRes: Int) {
    TODAY(WatchRoute.Today, R.string.nav_today),
    WORKOUT(WatchRoute.Workout, R.string.nav_workout),
    LOGS(WatchRoute.Logs, R.string.nav_logs),
    WATCH(WatchRoute.Watch, R.string.nav_watch),
    SETTINGS(WatchRoute.Settings, R.string.nav_settings)
}
