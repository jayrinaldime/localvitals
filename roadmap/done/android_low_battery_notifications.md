# Roadmap: Android App — Configurable Low-Battery Watch Notifications

**Status:** Planned  
**Target Area:** `android_app/` (`PreferencesRepository`, `WatchBleManager`, `SyncCoordinator`, `SettingsScreen` / `WatchScreen`, `AndroidManifest.xml`)

---

## Problem Statement

Currently, low-battery detection only exists on the Python backend:
- [`core/src/core/analytics/alerts.py`](../core/src/core/analytics/alerts.py) (`evaluate_low_battery`) hardcodes [`LOW_BATTERY_THRESHOLD_PCT = 10`](../core/src/core/config.py#L50).
- [`sync_server/src/sync_server/config.py`](../sync_server/src/sync_server/config.py) exposes `LOW_BATTERY_PCT` (`1–50`, default `10`) only as a server-wide `.env` setting for Home Assistant MQTT.

In `android_app/`, battery readings are synced from the watch (`0x03` / `0x73`) and from the server, but:
1. There is **no local Android notification** warning the user when the watch battery is low and they should charge soon.
2. There is **no user-facing setting** allowing the user to choose what battery percentage they consider "low".

---

## Proposed Solution

1. **User-Configurable Low-Battery Threshold & Alert Toggle:**
   - Persist two preferences in [`PreferencesRepository.kt`](../android_app/app/src/main/java/com/watchcompanion/app/data/prefs/PreferencesRepository.kt):
     - `lowBatteryAlertEnabled: Boolean` (default `true`).
     - `lowBatteryThresholdPct: Int` (range `5–50%`, e.g., `5%` steps or `1%` steps, default `15%` or `10%`).
   - Expose these controls in **Watch** (or **Settings → Watch / Notifications**) so the user can toggle low-battery alerts and pick their preferred threshold (e.g., slider or discrete chips/stepper).

2. **Android Local Notification (`POST_NOTIFICATIONS`):**
   - Add `<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />` to [`AndroidManifest.xml`](../android_app/app/src/main/AndroidManifest.xml) and request the runtime permission cleanly when the user enables/configures low-battery alerts (never blocking app usage if denied).
   - Register a dedicated notification channel (e.g., `watch_battery_alerts` — *"Watch Battery Alerts"*).
   - Whenever a fresh battery reading arrives (via phone BLE sync in [`WatchBleManager.kt`](../android_app/app/src/main/java/com/watchcompanion/app/ble/WatchBleManager.kt), unsolicited `0x73` battery push, or server sync in [`SyncCoordinator.kt`](../android_app/app/src/main/java/com/watchcompanion/app/data/sync/SyncCoordinator.kt)), evaluate:
     - `lowBatteryAlertEnabled == true`
     - `!isCharging`
     - `levelPct <= lowBatteryThresholdPct`
   - Post a local notification prompting the user to charge soon, e.g.:
     - **Title:** `"Watch battery is low (12%)"`
     - **Body:** `"Your watch is at 12% (threshold: 15%). Consider charging it soon."`
     - **Tap action:** Opens `MainActivity` directly to the **Watch** tab.

3. **Cycle-Based Deduplication & Auto-Dismissal:**
   - Track whether a low-battery notification has already been sent for the current discharge cycle (e.g., `lowBatteryNotifiedCycle: Boolean` + timestamp in DataStore) so repeated syncs don't spam the user.
   - Reset the cycle flag when the watch is charging (`isCharging == true`) or when battery recovers above `lowBatteryThresholdPct + 5%`.
   - Automatically cancel/dismiss the active low-battery notification as soon as a synced reading shows `isCharging == true` or `levelPct > lowBatteryThresholdPct + 5%`.

---

## Acceptance Criteria

- [ ] Users can enable/disable watch low-battery notifications and specify their custom low-battery percentage threshold (`5%–50%`) in `android_app/`.
- [ ] `AndroidManifest.xml` declares `POST_NOTIFICATIONS`, and the app handles runtime notification permission gracefully on Android 15+.
- [ ] When the watch is not charging and its battery level is at or below the user's configured threshold, `android_app/` posts a local notification advising the user to charge soon.
- [ ] Notifications are sent at most once per discharge cycle (no repeated spam across consecutive syncs) and auto-dismiss when the watch starts charging.
- [ ] Unit tests cover threshold evaluation, hysteresis/cycle reset, and notification suppression while charging, and `ktlint` passes.
