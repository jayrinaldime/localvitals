# Story 28.4: Android Settings UI — Dynamic Helio `HEALTH` Controls, Sync Interval &amp; Alarms Sheet

**Status:** `[ ]` Todo  
**Scope:** `android_app/` (`WatchSectionCallbacks.kt`, `WatchSensorSettingsCard.kt`, `WatchAlarmsSheet.kt`, `WatchViewModel.kt`, `SettingsScreen.kt`)

## Goal
Wire `HelioConfigHelpers` into `SettingsScreen` so paired **Amazfit Helio Strap** devices render driver-aware `HEALTH` controls, a per-device **Sync Interval** selector, and a **Vibration Alarms** management sheet—while preserving the exact existing `HK13_XXXX` Settings UI.

## Implementation Tasks
1. **Dynamic Sensor Settings Card (`WatchSensorSettingsCard.kt`):**
   - When `device.driverId == "zepp_helio_strap"`, parse `device.configSchemaJson` (with sensible Helio defaults via `HelioConfigHelpers`) and render bool toggles &amp; enum selectors (1s/1m/5m/10m/30m/OFF HR, All-Day SpO2, Sleep SpO2/OSA, All-Day Stress, AFib, High/Low HR alerts, External BLE HR Broadcast) with `Synced` / `Pending` / `Drift` badges.
   - Keep `qcwireless_hk13` rendering its existing 4-switch card unchanged.
2. **Per-Device Sync Interval Control (`WatchSectionCallbacks.kt`, `WatchViewModel.kt`):**
   - Add a `15m / 30m / 60m` sync interval selector on the Watch card persisting `DeviceEntity.syncIntervalMinutes` (`PENDING_PUSH` to server).
3. **Vibration Alarms Sheet (`WatchAlarmsSheet.kt`):**
   - Add an **"Alarms"** row/button on paired Helio Strap cards opening a Material 3 bottom sheet backed by `DeviceAlarmDao` (`list`, `add` with TimePicker + repeat days + snooze + label, `toggle`, `delete`, marked `PENDING_PUSH` for BLE Mod `15` &amp; server sync).

## Automated Unit Test &amp; Lint Criteria
- ViewModel &amp; UI unit tests covering Helio dynamic config updates, sync interval persistence, alarm CRUD + tombstone deletion, and `HK13_XXXX` UI regression check.
- `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-28-helio-strap-android-wiring-and-decoder-fixes/artifacts/`.)*
