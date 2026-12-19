# Story 16.2: Merge Watch Hardware, Sensor Settings & Battery Alerts into `SettingsScreen`

**Epic:** [Epic 16 — Navigation Simplification: Top-Right Profile Header & Watch-in-Settings Consolidation](./README.md)  
**Roadmap Spec:** [`roadmap/android_merge_watch_into_settings.md`](../../../roadmap/android_merge_watch_into_settings.md)  
**Status:** `Completed`

## Scope
Embed the paired/unpaired watch hardware cards, `BlePairingSheet`, Watch Sensor Settings, and Low-Battery Alerts from `WatchScreen` directly into `SettingsScreen` immediately below the **Profile** section, preserving all BLE, battery history, and config reconciliation functionality.

## Implementation Plan & Tasks

1. **Extract Reusable Watch Section Composables (`ui/watch/`):**
   - Expose/refactor the watch cards from `WatchScreen.kt` (e.g., `WatchFeedbackBanner`, `WatchEmptyStateCard`, `WatchNoWatchHintCard`, `WatchPairedCard`, `WatchSensorSettingsCard`, `WatchBatteryAlertsCard`, `rememberBlePermissionGate`) so `SettingsScreen` can compose them cleanly without duplicating BLE UI logic.
   - Confirm whether `WatchSensorSettingsCard` and `WatchBatteryAlertsCard` render inline right beneath `WatchPairedCard` or behind an expandable/sub-row toggle (per user preference before coding).

2. **Compose Watch Section Inside `SettingsScreen` (`SettingsScreen.kt`, `WatchNavHost.kt`):**
   - Pass `WatchUiState` and watch callbacks (`onOpenPairingSheet`, `onDismissPairingSheet`, `onStartBleScan`, `onStopBleScan`, `onBlePermissionDeny`, `onPairWatch`, `onFindWatch`, `onUpdateHrConfig`, `onUpdateSimpleConfig`, `onDismissWatchFeedback`, `onToggleLowBatteryAlert`, `onSetLowBatteryThresholdPct`, `onOpenBatteryHistory`) into `SettingsTabDestination` / `SettingsScreen` (grouping watch callbacks into a clean `WatchSectionCallbacks` data class to keep parameter counts under `detekt`'s `LongParameterList` limit).
   - Enforce the exact `LazyColumn` section order in `SettingsScreen`:
     1. **Profile** (`ProfileSummaryCard`)
     2. **Watch** (`WatchFeedbackBanner` if active, then `WatchEmptyStateCard` + hint when unpaired OR `WatchPairedCard` + `WatchSensorSettingsCard` + `WatchBatteryAlertsCard` when paired)
     3. **Server & Sync** (`ServerSyncSectionCard`)
     4. **Home Wi-Fi** (`HomeWifiSectionCard`)
     5. **Offline Storage** (`OfflineStorageSectionCard`)
     6. **Theme & About** (`ThemeAboutSectionCard`)
   - Host `BlePairingSheet` from `SettingsScreen` when `watchUiState.showPairingSheet` is true.
   - Wire `onOpenBatteryHistory` to navigate to `WatchRoute.MetricDetail(MetricType.BATTERY.name, null)` so tapping the battery pill inside Settings opens the Battery History detail chart and pressing back returns to Settings.

3. **Localization & Styling:**
   - Ensure all section headers and labels use `stringResource(R.string.*)` in `app/src/main/res/values/strings.xml` (`AD-007`) and `WatchTheme.colors.*` with `tabularNumerals`.

4. **Tests & Verification:**
   - Update `SettingsScreenUiTest` and `WatchScreenUiTest` (or consolidate into `SettingsWatchSectionUiTest`) to verify section ordering (Profile first, Watch second), unpaired `Scan & Pair`, paired `Find Watch`, tappable battery pill → `MetricType.BATTERY`, Sensor Settings updates, and Battery Alerts toggle/slider inside `SettingsScreen`.
   - Run `./gradlew ktlintFormat` and `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- [ ] `SettingsScreen` displays **Profile** first, immediately followed by **Watch** hardware controls, then **Server & Sync**, **Home Wi-Fi**, **Offline Storage**, and **Theme & About**.
- [ ] Unpaired state in `SettingsScreen` shows `Scan & Pair` and opens `BlePairingSheet` with full BLE scan & pairing flow.
- [ ] Paired state in `SettingsScreen` shows watch name, tappable battery pill navigating to `MetricType.BATTERY`, relative last sync age, `Find Watch`, `WatchSensorSettingsCard`, and `WatchBatteryAlertsCard`.
- [ ] Parameter lists stay clean and `detekt` / `ktlintCheck` pass with zero warnings or suppressions.
- [ ] Automated unit & Compose UI tests verify both Profile/Server and Watch sections in `SettingsScreen`.

## Evidence & Artifacts
- [`artifacts/story-16.3-verification.log`](./artifacts/story-16.3-verification.log) — Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`) including `WatchScreenUiTest`.
