# Story 7.3: Configurable Low-Battery Watch Notifications

**Epic:** [Epic 7 — UI Consistency, Always-Available Watch Controls & Battery Insights](./README.md)  
**Roadmap Spec:** [`roadmap/done/android_low_battery_notifications.md`](../../../../roadmap/done/android_low_battery_notifications.md)  
**Status:** `Completed`

## Scope
Allow users to configure a custom low-battery percentage threshold (`5%–50%`) and toggle low-battery alerts, declare and request `POST_NOTIFICATIONS`, and post a deduplicated local Android notification (once per discharge cycle, auto-dismissed when charging or recovered) whenever fresh watch battery telemetry arrives.

## Implementation Plan & Tasks

1. **Persist Low-Battery Preferences & Cycle State (`PreferencesRepository.kt`):**
   - Add to `AppPreferences`:
     - `lowBatteryAlertEnabled: Boolean = true`
     - `lowBatteryThresholdPct: Int = DEFAULT_LOW_BATTERY_THRESHOLD_PCT` (`15`, validated `5..50`)
     - `lowBatteryNotifiedCycle: Boolean = false`
     - `lowBatteryNotifiedAtUtc: Long? = null`
   - Add DataStore keys and suspend setters (`setLowBatteryAlertEnabled`, `setLowBatteryThresholdPct`, `setLowBatteryNotifiedCycle`).

2. **Pure-Kotlin Alert Evaluator (`notifications/LowBatteryAlertEvaluator.kt`):**
   - Create `LowBatteryAlertEvaluator` (zero `android.*` imports) taking `(enabled, thresholdPct, notifiedCycle, levelPct, isCharging)` and returning a sealed `LowBatteryAlertDecision` (`Notify`, `DismissAndResetCycle`, `ResetCycleOnly`, `NoOp`).
   - Enforce `+5%` hysteresis: reset cycle and dismiss when `isCharging || levelPct > thresholdPct + 5`.

3. **Android Notification Channel & Notifier (`notifications/WatchBatteryNotifier.kt`):**
   - Register channel `watch_battery_alerts` (*"Watch Battery Alerts"*) on `NotificationManager`.
   - Check `POST_NOTIFICATIONS` permission safely (no-op if denied).
   - Post localized notification (*"Watch battery is low (12%)"* / *"Your watch is at 12% (threshold: 15%). Consider charging it soon."*) with a `PendingIntent` launching `MainActivity` with `EXTRA_INITIAL_TAB = "watch"`.
   - Provide `dismiss()` to cancel the active notification on charge/recovery.

4. **Manifest, Deep-Link Routing & Battery Ingestion Hooks:**
   - Declare `<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />` in `AndroidManifest.xml`.
   - Handle `EXTRA_INITIAL_TAB` in `MainActivity.kt` (`onCreate` & `onNewIntent`) and pass initial/requested tab to `WatchAppShell` (`WatchNavHost.kt`).
   - Wire `LowBatteryAlertEvaluator` + `WatchBatteryNotifier` in `AppContainer.kt` and invoke whenever a fresh `BatteryReadingEntity` is persisted via `WatchBleManager` (`0x03` / unsolicited `0x73`) or `SyncCoordinator` pull.

5. **User Settings UI (`WatchScreen.kt` / `SettingsScreen.kt`):**
   - Expose the low-battery alert toggle and threshold selector (`5%–50%` slider or `5%` step chips) in `WatchScreen` (and/or `SettingsScreen`), requesting `POST_NOTIFICATIONS` runtime permission cleanly when enabled (never blocking app usage if denied).
   - Add strings to `app/src/main/res/values/strings.xml` (`AD-007`).

6. **Tests & Verification:**
   - Add unit tests for `PreferencesRepository` (threshold bounds & cycle persistence), `LowBatteryAlertEvaluator` (threshold boundary, charging suppression, cycle deduplication, `+5%` hysteresis reset, auto-dismiss), and Compose UI tests for the alert controls.
   - Run `./gradlew ktlintFormat` and `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- [x] Users can enable/disable watch low-battery notifications and specify their custom low-battery percentage threshold (`5%–50%`) in `android_app/`.
- [x] `AndroidManifest.xml` declares `POST_NOTIFICATIONS`, and the app handles runtime notification permission gracefully on Android 15+.
- [x] When the watch is not charging and its battery level is at or below the user's configured threshold, `android_app/` posts a local notification advising the user to charge soon.
- [x] Notifications are sent at most once per discharge cycle (no repeated spam across consecutive syncs) and auto-dismiss when the watch starts charging.
- [x] Unit tests cover threshold evaluation, hysteresis/cycle reset, and notification suppression while charging, and `ktlint` passes.

## Evidence & Artifacts
- [`story-7.3-verification.txt`](./artifacts/story-7.3-verification.txt) — `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` (`BUILD SUCCESSFUL` with JDK 21)
