# Epic 7: UI Consistency, Always-Available Watch Controls & Battery Insights

**Status:** `Completed`

## Goal
Deliver the post-v1.0 Android UI & UX refinements across **Today**, **Logs**, **Watch**, **Settings**, and **Metric Detail**:
1. Pin and unify a shared `WatchDateHeader` across `Today`, `Logs → Daily Notes`, and `MetricDetailScreen` (with date stepping & calendar picker inside vital details), and enforce uniform width/height on the 2×2 Today vitals cards.
2. Remove the `At Home` vs `Away` UI split on `WatchScreen` so `Find Watch`, `Live Measurements`, and sensor settings are always available, add **"Measure Live"** inside `MetricDetailScreen` (Heart Rate, SpO2, Stress/HRV), unify Today/Logs pull-to-refresh (Watch BLE first → Server sync if reachable), remove redundant manual sync buttons, and remove the persistent top-bar `StatusPill` (surfacing sync diagnostics in Settings).
3. Add user-configurable low-battery watch notifications (`5%–50%` threshold, cycle-based deduplication, and auto-dismiss on charge).
4. Make the battery indicator on `WatchScreen` tappable to open a full `MetricType.BATTERY` history chart (`1D`/`7D`/`30D`) with charging annotations and touch scrubbing.

## Storyboard — Unified Navigation, Always-On Watch Controls & Battery Insights

```mermaid
flowchart TD
    HDR["Pinned WatchDateHeader<br/>Today · Logs (Daily Notes) · MetricDetail<br/>(Prev/Next + Calendar Picker + Today Jump)"] --> TODAY["Today Tab<br/>Uniform 2x2 Vitals Grid<br/>Unified Pull-to-Refresh (BLE -> Server)"]
    TODAY -->|"Tap Vital Card"| DET["MetricDetailScreen<br/>Date Switching + 'Measure Live' (HR/SpO2/HRV/Stress)<br/>No Top-Bar StatusPill"]
    WATCH["Watch Tab (Unified Paired View)<br/>Find Watch · Live Measurements · Sensor Settings<br/>(Always Available Home or Away)"] -->|"Tap Battery Pill"| BAT["MetricDetail: BATTERY<br/>1D / 7D / 30D · 0-100% + Charging Markers"]
    WATCH -->|"Low Battery <= Threshold"| NOTIF["Local Android Notification<br/>1x per Discharge Cycle · Auto-Dismiss on Charge"]
    SET["Settings -> Server & Sync<br/>Reachability, Last Watch/Server Sync, Pending Count"]
```

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 7.1](./story-7.1-date-header-detail-date-switching-and-vitals-grid.md) | Date Header Consistency, Detail Date Switching & Uniform Vitals Grid | `[x]` Completed |
| [Story 7.2](./story-7.2-always-available-watch-actions-and-seamless-sync.md) | Always-Available Watch Actions, In-Detail Live Measure & Seamless Sync | `[x]` Completed |
| [Story 7.3](./story-7.3-configurable-low-battery-watch-notifications.md) | Configurable Low-Battery Watch Notifications | `[x]` Completed |
| [Story 7.4](./story-7.4-watch-battery-history-detail-view.md) | Watch Battery History Detail View (`MetricType.BATTERY`) | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)

Run via `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` (using `FakeWatchSimulator` + `MockWebServer` + Robolectric + Compose UI tests):
- [x] **Shared `WatchDateHeader` & Detail Date Switching:** Unit and Compose UI tests verify pinned headers in `TodayScreen` and `LogsScreen` (`Daily Notes`), `MetricDetailViewModel` date stepping/selection across `1D`/`7D`/`30D`/`90D`/`1Y`, scrub readout reset on date change, and uniform 2×2 vitals card sizing.
- [x] **Always-Available Watch Controls & Unified Sync:** Unit and Compose UI tests verify `WatchScreen` exposes `Find Watch`, `Live Measurements`, and sensor settings regardless of `BleHandoffState`, `Today`/`Logs` pull-to-refresh always runs Watch BLE → Server sync, `StatusPill` and redundant manual sync buttons are removed, `SettingsScreen` displays sync diagnostics, and `MetricDetailScreen` launches `LiveMeasurementBottomSheet` for HR, SpO2, and HRV/Stress.
- [x] **Low-Battery Notification Evaluator & Preferences:** Unit tests verify `PreferencesRepository` threshold (`5..50`) persistence, `LowBatteryAlertEvaluator` boundary conditions, charging suppression, single-notification-per-cycle deduplication, `+5%` hysteresis reset, and auto-dismissal on charge.
- [x] **Battery History Detail Chart & DAO:** Unit and Compose UI tests verify `DashboardDao.observeBatteryReadings`, `MetricChartBuilder` `MetricType.BATTERY` series/charging annotations/empty range, and tapping the `WatchScreen` battery indicator navigates to `MetricType.BATTERY`.

## User Acceptance Criteria (On-Device APK Testing)

Install the Epic 7 APK on your Android 15–17 phone and verify:
- [ ] **Pinned Date Headers & Uniform Vitals:** Scroll down on `Today` and `Logs → Daily Notes` and confirm the date header stays pinned; tap any vital card and switch dates/pick from calendar inside `MetricDetailScreen`; verify all 4 Today vitals cards have identical width and height in both populated and empty states.
- [ ] **Always-Available Watch & Seamless Sync:** While connected to Home Wi-Fi, open `Watch` and verify `Find Watch`, `Live Measurements`, and sensor settings are all visible and functional; tap **"Measure Live"** inside Heart Rate / SpO2 / HRV & Stress detail views; pull to refresh on `Today` and `Logs` and confirm BLE + Server sync run without a top-right `StatusPill`; check sync timestamps & pending count in `Settings → Server & Sync`.
- [ ] **Low-Battery Notifications:** Set a test threshold above the watch's current battery (e.g., `50%`) and sync; confirm a single local notification fires, tapping it opens the `Watch` tab, repeated syncs do not duplicate it, and placing the watch on the charger auto-dismisses it.
- [ ] **Battery History Detail:** Tap the battery pill on `WatchScreen` and scrub across `1D` / `7D` / `30D` battery level & charging markers.

## Out of Scope
- Cross-platform features (`gym_workout_tracking.md`, `diet_and_calorie_tracking.md`, `measurement_reminders.md`, `medication_reminders.md`, external BLE peripherals).
