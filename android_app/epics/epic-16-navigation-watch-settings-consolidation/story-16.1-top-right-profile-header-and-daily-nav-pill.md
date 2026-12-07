# Story 16.1: Top-Right Profile Header Navigation & Streamlined Daily `FloatingNavPill`

**Epic:** [Epic 16 — Navigation Simplification: Top-Right Profile Header & Watch-in-Settings Consolidation](./README.md)  
**Roadmap Spec:** [`roadmap/android_merge_watch_into_settings.md`](../../../roadmap/android_merge_watch_into_settings.md)  
**Status:** `Completed`

## Scope
Move the profile avatar to the top-right of `WatchTopBar` as the navigation trigger for **Settings**, convert `WatchRoute.Settings` into a pushed full-screen destination with a `←` back bar (hiding `FloatingNavPill`), and remove `Watch` and `Settings` from `FloatingNavPill` so only daily-use tabs (`Today`, `Logs`) remain.

## Implementation Plan & Tasks

1. **Update `WatchTopBar` (`StatusPill.kt`):**
   - Place the active tab title (`top_bar_title`) cleanly on the **left** and the tappable `ProfileAvatarBadge` (`top_bar_profile_avatar`) on the **top-right** (`Arrangement.SpaceBetween`).
   - Add an optional `showLowBatteryBadge: Boolean = false` indicator (subtle amber/rose dot on the avatar corner) when the paired watch battery is at or below the user's configured threshold.
   - Ensure accessible `contentDescription` via `stringResource(R.string.*)` (e.g., "Open Profile and Settings") and a comfortable `48.dp` minimum touch target.

2. **Streamline `TopLevelTab` & `FloatingNavPill` (`WatchRoutes.kt`, `FloatingNavPill.kt`):**
   - Remove `TopLevelTab.WATCH` and `TopLevelTab.SETTINGS`, leaving `TopLevelTab.TODAY` and `TopLevelTab.LOGS`.
   - Remove unused `Watch` and `Settings` icon mappings in `FloatingNavPill.kt`.
   - Adjust `FloatingNavPill` horizontal sizing so that when `TopLevelTab.entries.size <= 2`, the frosted pill uses a clean centered compact width (e.g., `widthIn(min = 200.dp, max = 260.dp)` or balanced padding) instead of stretching 2 items edge-to-edge, while automatically scaling back up when 3+ tabs exist in future epics.

3. **Convert `WatchRoute.Settings` to a Pushed Destination (`WatchNavHost.kt`):**
   - Wire `WatchTopBar(onProfileClick = { navController.navigate(WatchRoute.Settings) { launchSingleTop = true } })`.
   - Update `shouldShowChrome` so `WatchRoute.Settings` hides the shared `WatchTopBar` and `FloatingNavPill` (matching `MetricDetailScreen` and `OpenSourceLicensesScreen`).
   - Add a clean `← Settings` top bar inside `SettingsScreen` (or its destination wrapper) with `onBack = { navController.popBackStack() }`.
   - Remove `WatchRoute.Watch` from `WatchRoutes.kt` and `WatchNavHost.kt` (handing off any deep-link / empty-state routing cleanly in Story 16.3).

4. **Tests & Verification:**
   - Update `NavigationShellUiTest` to verify 2 tabs in `FloatingNavPill` (`Today`, `Logs`), top-right `top_bar_profile_avatar` visibility and click navigation to `Settings`, hidden bottom pill on `Settings`, and back navigation returning to the prior tab.
   - Run `./gradlew ktlintFormat` and `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- [ ] `FloatingNavPill` displays only `Today` and `Logs` with balanced, centered compact proportions (no `Watch` or `Settings` tab).
- [ ] `WatchTopBar` shows the active tab title on the left and a tappable Profile Avatar on the top-right (`48.dp` touch target, localized content description).
- [ ] Tapping the top-right Profile Avatar pushes `WatchRoute.Settings` as a full-screen screen with a `←` back bar and hides `FloatingNavPill`.
- [ ] Pressing back from `Settings` returns smoothly to the previous tab (`Today` or `Logs`) without losing tab state.
- [ ] `NavigationShellUiTest` and full Gradle verification gate pass.

## Evidence & Artifacts
- [`artifacts/story-16.3-verification.log`](./artifacts/story-16.3-verification.log) — Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`) including `WatchAppShellTest`.
