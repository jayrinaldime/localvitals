# Story 27.3: Android Helio Pairing, Dynamic Settings, Alarms &amp; New Metric Charts UI

**Status:** `[x]` Completed  
**Scope:** `android_app/`

## Goal
Update `Settings → Watch`, `Today`, and `MetricDetailScreen` in `android_app/` so users can pair/configure the Amazfit Helio Strap (including its `authKey`, 29 `HEALTH` settings, per-device sync cadence, and vibration alarms) and view 1-min HR, Skin Temperature, Respiratory Rate, and BioCharge/PAI charts offline.

## Implementation Tasks
1. **Pairing &amp; Key Setup (`BlePairingSheet` / `SettingsScreen`):**
   - Detect `"Amazfit Helio Strap"` / `"Stuttgart"` / `0000fee0` alongside `HK13_XXXX` in `BleScanner`.
   - Prompt for the 16-byte hex `authKey` (paste/masked input, validated before saving to Android Keystore) and run a live Phase 2 ECDH auth verification before completing pairing.
2. **Dynamic Watch Settings &amp; Alarms (`WatchSensorSettingsCard` + `WatchAlarmsSheet`):**
   - Render sensor controls dynamically from `config_schema_json` (preserving `HK13_XXXX` layout) and add a **Vibration Alarms** management sheet for Helio Strap.
   - Add per-device **Sync Interval** selector (`15m` / `30m` / `60m`).
3. **Today &amp; Metric Detail Charts (`TodayScreen`, `MetricDetailScreen`, `MetricChartBuilder`):**
   - Prefer 1-min HR (`avg`/`min`/`max`) when available with seamless 5-min fallback.
   - Add **Skin Temperature (°C + delta)**, **Respiratory Rate**, and **BioCharge / PAI** cards &amp; detail views (shown conditionally when data exists).

## Automated Unit Test &amp; Lint Criteria
- ViewModel &amp; `MetricChartBuilder` unit tests for Helio Strap pairing validation, dynamic config schema rendering, alarm CRUD, and 1-min/Skin Temp/Readiness chart builders.
- `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Evidence &amp; Artifacts
- [`artifacts/story-27.3-ui-helpers-and-alarms-verification.md`](./artifacts/story-27.3-ui-helpers-and-alarms-verification.md)
