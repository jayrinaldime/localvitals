# Story 7.2: Always-Available Watch Actions, In-Detail Live Measure & Seamless Sync

**Epic:** [Epic 7 — UI Consistency, Always-Available Watch Controls & Battery Insights](./README.md)  
**Roadmap Spec:** [`roadmap/done/android_watch_actions_always_available.md`](../../../../roadmap/done/android_watch_actions_always_available.md)  
**Status:** `Completed`

## Scope
Decouple watch BLE controls from `BleHandoffState` (`AtHome` vs `Away`), expose **"Measure Live"** inside `MetricDetailScreen` for HR/SpO2/HRV/Stress, unify Today/Logs pull-to-refresh (Watch BLE → Server), remove redundant manual sync buttons (`WatchScreen` & `SettingsScreen`), remove the persistent top-bar `StatusPill` + `SyncStatusBottomSheet`, and surface sync diagnostics in `SettingsScreen`.

## Implementation Plan & Tasks

1. **Unify `WatchScreen` (Always-Available Watch Controls):**
   - In `WatchScreen.kt`: remove the `if (uiState.isAtHome)` branch (`WatchHomeCard` vs `WatchAwayCard`) and remove `Sync Watch Now` and `Force Phone BLE Sync` buttons.
   - Render one unified paired-watch card (watch name, battery pill, last sync age, `Find Watch` button) + `LiveMeasurementGrid` + `WatchSensorSettingsCard` whenever `uiState.isWatchPaired` is true, regardless of Home/Away/Offline state.
   - In `WatchViewModel.kt`: clean up unused `WatchFeedback.SyncSkippedAtHome` or `syncWatchNow`/`forcePhoneBleSync` if no longer triggered from `WatchScreen` (preserving `WatchBleManager.syncWatch()` for pull-to-refresh).

2. **Add "Measure Live" Inside `MetricDetailScreen`:**
   - In `MetricDetailScreen.kt` & `WatchNavHost.kt` (`MetricDetailDestination`):
     - For `MetricType.HEART_RATE` (`LiveMetricType.HR`), `MetricType.SPO2` (`LiveMetricType.SPO2`), and `MetricType.STRESS_HRV` (`LiveMetricType.HRV` and `LiveMetricType.STRESS`), show a **"Measure Live"** action button/row when a watch is paired (disabled with a clear prompt if BLE permissions are missing or a BLE sync is currently busy).
     - Launch `LiveMeasurementBottomSheet` using `WatchViewModel` (and `rememberBlePermissionGate`), preserving `AD-012` `0x6A` stop cleanup on dismiss/`ON_STOP`.

3. **Unify Pull-to-Refresh on Today & Logs (Watch BLE First → Server Sync):**
   - In `TodayViewModel.kt` (`refresh()`) and `WatchNavHost.kt` (`LogsTabDestination` `onRefresh`):
     - Always attempt `WatchBleManager.syncWatch()` first when a watch is paired (do not skip BLE when `BleHandoffState.AtHome`).
     - When BLE sync finishes (or if no watch is paired / BLE fails), run `SyncCoordinator.syncNow()` whenever the server is reachable (Home LAN or VPN), avoiding duplicate pushes if `WatchBleManager.syncWatch()` already pushed.
   - Keep `MainActivity.kt` `ON_RESUME` foreground sync intact.

4. **Remove Persistent `StatusPill` & Redundant Settings Sync Button:**
   - In `StatusPill.kt`, `WatchNavHost.kt`, and `MainActivity.kt`: remove `StatusPill` from `WatchTopBar` and remove `SyncStatusBottomSheet` from `WatchAppShell`.
   - In `SettingsScreen.kt`: remove the **"Sync with Server"** button (`settings_sync_server_btn`) from `ServerSyncSectionCard`; surface server reachability / connection mode, last watch sync timestamp, last server sync timestamp, and pending-queue count in `ServerSyncSectionCard`.
   - Update Watch & Settings copy in `app/src/main/res/values/strings.xml` so Home Wi-Fi / Server settings clearly govern **server sync** only.

5. **Docs & Verification:**
   - Append `AD-014` to `android_app/docs/decisions.md` documenting the decoupling of BLE controls from `BleHandoffState` and removal of `StatusPill`.
   - Update/add tests in `WatchScreenUiTest`, `WatchViewModelTest`, `TodayViewModelTest`, `SettingsScreenUiTest`, `MetricDetailScreenUiTest`, and `NavigationShellUiTest`.
   - Run `./gradlew ktlintFormat` and `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- [x] `Find Watch`, `Live Measurements`, and `Watch Sensor Settings` are visible and functional on `WatchScreen` whether the user is on Home Wi-Fi, VPN, or Away/Offline.
- [x] `Sync Watch Now` and `Force Phone BLE Sync` buttons are removed from `WatchScreen` (and `Sync with Server` is removed from **Settings → Server & Sync**).
- [x] `MetricDetailScreen` provides a **"Measure Live"** action for Heart Rate, SpO2, and Stress/HRV (launching `LiveMeasurementSheet` directly from the metric view).
- [x] Pull-to-refresh on both **Today** and **Logs** always runs **Watch BLE sync first**, followed by **Server sync** if the server is reachable (Home LAN or VPN), regardless of Home vs. Away state.
- [x] Returning the app from background to foreground automatically triggers sync (`ON_RESUME`).
- [x] **Settings → Server & Sync** no longer shows a manual **"Sync with Server"** button (`settings_sync_server_btn`), and instead surfaces server reachability, last sync timestamps, and pending-queue status.
- [x] The persistent `StatusPill` and `SyncStatusBottomSheet` are removed from `WatchTopBar` across all tabs.
- [x] Being away from home without VPN only disables/defers **server sync**, never local watch BLE actions.
- [x] `WatchScreen` no longer hides watch capabilities behind an `At Home` vs `Away` mode split.
- [x] Existing Watch & MetricDetail UI tests, ViewModel unit tests, and `ktlint` pass.

## Evidence & Artifacts
- [`story-7.2-verification.txt`](./artifacts/story-7.2-verification.txt) — `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` (`BUILD SUCCESSFUL` with JDK 21)
