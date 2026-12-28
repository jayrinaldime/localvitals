# Epic 28: Amazfit Helio Strap — Android End-to-End Wiring &amp; Live Overnight Decoder Fixes

**Status:** `Ongoing`

## Goal
Close every integration gap discovered during live on-device APK testing (`v0.2.0`) and live overnight Helio Strap capture:
1. **Wire all Epic 27 Android building blocks into production flows**—`BlePairingSheet` `authKey` prompt + ECDH verification, `WatchBleManager` dispatch to `ZeppHelioClient` (sync, Find Watch, configs, alarms, live `0x2A37`), dynamic Helio `HEALTH` settings + sync interval + alarms UI in `SettingsScreen`, and Today/Detail charts for 1-min HR, Skin Temp, Respiratory Rate, and BioCharge/PAI.
2. **Fix live-verified decoder bugs** discovered against real overnight strap telemetry (`0x4E` HRV SDNN byte alignment, plus `0x48` sleep / `0x13` stress multi-segment validation) in both `core/` and `android_app/`.

> **Roadmap Spec:** [`roadmap/ble_amazfit_helio_strap.md`](../../roadmap/ble_amazfit_helio_strap.md)  
> **Depends On:** [Epic 27](../epic-27-helio-strap-android-companion/README.md)  
> **Scope:** `android_app/` + `core/src/core/ble/zepp/decoders.py`

---

## Root Cause Summary (`v0.2.0` On-Device Audit)
- `BleScanner.kt` correctly detects `"Amazfit Helio Strap"` and tags `driverId = "zepp_helio_strap"`, and `ZeppHelioClient`, `SecureTokenStore.saveDeviceAuthKey`, `HelioConfigHelpers`, Room `v8` entities/DAOs, and `WorkoutBleSessionController` (`0x2A37` cardio HR) are implemented.
- **Unwired gaps:**
  1. `BlePairingSheet.kt` + `WatchViewModel.pairScannedWatch()` never prompt for the 16-byte `authKey` and immediately call `pairWatch(watch)`.
  2. `WatchBleManager.kt` still instantiates only `WatchProtocolClient` (`HK13_XXXX`)—`ZeppHelioClient` has **zero production callers**.
  3. `WatchSectionCallbacks.kt` / `SettingsScreen.kt` still render only the 4 `HK13_XXXX` switches (no `authKey` setup/update, dynamic Helio settings, sync interval, or alarms sheet).
  4. `TodayScreen` / `MetricDetailScreen` / `MetricChartBuilder` do not yet query the Room `v8` Helio DAOs (`HeartRate1m`, `SkinTemperature1m`, `SleepRespiratoryRate`, `DailyReadiness`).
  5. Live overnight capture revealed `decode_hrv_sdnn_0x4e` mis-parses the 18-byte `0x4E` record (1989 timestamp / `4015 ms`).

---

## Story Dependency Flow

```mermaid
flowchart LR
    S1["Story 28.1<br/>Live Overnight Decoder<br/>Fixes (0x4E / 0x48 / 0x13)"] --> S3["Story 28.3<br/>Wire WatchBleManager<br/>to ZeppHelioClient"]
    S2["Story 28.2<br/>Android Pairing authKey<br/>Prompt &amp; ECDH Verify"] --> S3
    S3 --> S4["Story 28.4<br/>Dynamic Helio Settings,<br/>Sync Interval &amp; Alarms UI"]
    S3 --> S5["Story 28.5<br/>Today &amp; Detail Charts<br/>(1m HR, Temp, Resp, PAI)"]
```

## Stories

| Story | Scope | Title | Status |
| --- | --- | --- | --- |
| [Story 28.1](./story-28.1-live-overnight-decoder-fixes.md) | `core/`, `android_app/` | Fix `0x4E` HRV SDNN Decoder &amp; Validate `0x48` Sleep / `0x13` Stress Against Live Overnight Capture | `[~]` Ongoing |
| [Story 28.2](./story-28.2-android-pairing-authkey-prompt-and-ecdh-verify.md) | `android_app/` | Wire `BlePairingSheet` &amp; `WatchViewModel` 16-Byte `authKey` Prompt, Keystore Save &amp; Live ECDH Verification | `[~]` Ongoing |
| [Story 28.3](./story-28.3-wire-watch-ble-manager-to-zepp-helio-client.md) | `android_app/` | Wire `WatchBleManager` `driverId` Dispatch to `ZeppHelioClient` (Sync, Find Watch, Configs, Alarms &amp; Live `0x2A37`) | `[~]` Ongoing |
| [Story 28.4](./story-28.4-android-settings-dynamic-helio-controls-and-alarms-ui.md) | `android_app/` | Wire `SettingsScreen` Dynamic Helio `HEALTH` Controls, Per-Device Sync Interval &amp; Vibration Alarms Sheet | `[~]` Ongoing |
| [Story 28.5](./story-28.5-android-today-and-detail-high-res-helio-charts.md) | `android_app/` | Wire `Today` &amp; `MetricDetailScreen` to Room `v8` Helio DAOs (1-Min HR, Skin Temp, Resp Rate &amp; BioCharge/PAI) | `[~]` Ongoing |

---

## Automated Verification Gate
- Python: `uv run pytest core/ && uv run ruff check core/ && uv run black --check core/ && uv run mypy core/`
- Android: `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`

## User Acceptance Criteria (On-Device APK)
- [ ] Scanning in `Settings → Watch` finds **Amazfit Helio Strap**, tapping it opens the 16-byte `authKey` prompt, validates &amp; verifies Phase 2 ECDH against the strap, and saves the key in Android Keystore.
- [ ] Pulling to refresh syncs live Helio Strap data (HR, Sleep, SpO2, Stress, HRV, Skin Temp, Respiratory Rate, PAI/BioCharge) into Room and pushes cleanly to the home server.
- [ ] **Find Watch** vibrates the Helio Strap (Mod `24`), dynamic Helio `HEALTH` settings &amp; vibration alarms save and reconcile on sync, and `HK13_XXXX` continues working unchanged.
- [ ] `Today` and `MetricDetailScreen` display 1-min HR, Skin Temperature, Overnight Respiratory Rate, and BioCharge/PAI cards/charts when Helio data is present.
