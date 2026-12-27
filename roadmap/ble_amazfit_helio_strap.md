# Feature: Amazfit Helio Strap (`stuttgartw`) Local BLE Wearable Integration

> **Status:** Planned (`Epics 23–27`, `D-033`)  
> **Target Components:** `core/` · `sync_server/` · `cli/` · `web_dashboard/` · `android_app/` · `skills/health-coach/`  
> **Related Roadmap:** [`device_digital_twin_architecture.md`](./device_digital_twin_architecture.md) · [`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md) · [`done/gym_workout_tracking.md`](./done/gym_workout_tracking.md)

---

## 1. Goal & Motivation

Add **100% local, zero-cloud BLE support** for the **Amazfit Helio Strap** (`stuttgart` / `stuttgartw`, Firmware `3.27.0.1`) alongside the existing **`HK13_XXXX` (QWatch Pro)** watch—enabling full-time replacement of the official Zepp mobile app while relying exclusively on **LocalVitals** (`sync_server`, `web_dashboard`, `android_app`, `cli`, and `health-coach`).

### Resolved Architectural Decisions (`D-033`)
1. **Full Zepp Replacement:** Pull all supported health/biometric GDSP streams (35 firmware-advertised streams) and implement full on-strap controls (29 `HEALTH` settings via Mod `10`, vibration alarms via Mod `15`, user biometric profile via Mod `23`, custom Find Device vibration via Mod `24`, and RTC clock sync via `0x2A2B`) so the Zepp app is no longer needed day-to-day. *(Note: never unpair/unbind the strap in Zepp unless re-extracting the rotated 16-byte `authKey`.)*
2. **Incremental Vertical Rollout (Option A):**
   - **Milestone 1 (Epics 23–24):** Complete remaining wire-level decoders & clean-room protocol spec → build `WearableDriverRegistry`, `DeviceSecretStore`, `QcWirelessHk13Driver` (zero-regression wrapper), and `ZeppHelioStrapDriver` in `core/` writing canonical rollups → wire multi-watch `sync_server` + `cli`.
   - **Milestone 2 (Epics 25–27):** Add additive high-resolution & new-biometric ORM tables (`1m`/`1s` HR, skin temp, respiratory rate, OSA, PAI/BioCharge, AFib, auto-workouts) → upgrade `web_dashboard` (dynamic settings/alarms/charts) → port driver, `0x2A37` live cardio HR, and UI to `android_app`.
3. **Per-Device Sync Cadence:** Configurable `sync_interval_minutes` per watch (e.g., `15 min` default for Helio Strap using incremental per-stream GDSP cursors vs. `30 min` for `HK13_XXXX`), serialized safely under `sync_server`'s shared `_ble_lock`.
4. **Dual-Layer Persistence (Canonical Rollups + High-Res Additive Tables):**
   - Every Helio Strap sync rolls up into existing canonical tables (`heart_rate_5m`, `activity_15m`, `daily_activity_summary`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `sleep_sessions`/`sleep_segments`, `battery_readings`) so Energy Score, multi-watch merging (`core/queries/merge.py`), 7D/30D/1Y trends, Home Assistant MQTT, and `health-coach` work immediately with zero regressions to `HK13_XXXX`.
   - High-resolution and new-domain data is persisted additively: `heart_rate_1m` (`avg`/`min`/`max`/`count`), `heart_rate_1s_blocks` (lossless 300-byte packed 5-min blobs = `288 rows/day` instead of `86,400 rows/day`), `activity_1m`, `spo2_readings` (5-min), `stress_1m`, `skin_temperature_1m`, `sleep_respiratory_rate`, `daily_readiness_metrics`, and auto-detected workouts into `workout_sessions` + `workout_hr_samples`.

---

## 2. Protocol & Security Overview

- **Transport:** ZeppOS Channel V2 (`00000016` / `00000017` framed + `0x04` ACK), GDSP data stream (`00000005`), Huami Battery (`00000006`), Standard Current Time (`0x2A2B`), and Standard BLE Heart Rate Service (`0x2A37`, 1 Hz + RR intervals).
- **Authentication & Encryption:** Phase 2 local auth on `AuthModule2` (Mod `130` / `0x0082`) using pure-Python/Kotlin **NIST B-163 ECDH** (`GF(2^163)`) + **AES-128-ECB** with the device's 16-byte persistent `authKey`, plus `o4g` per-session AES-128-ECB + CRC32 + nonce encryption for encrypted modules (`10`, `23`, `24`, `25`, etc.).
- **Non-Destructive Sync:** GDSP Module `75` (`0x004B`) `0x01 → 0x02 → 0x03 0x00` closes each transfer cleanly without erasing the strap's circular buffer.
- **Secret Storage:** The 16-byte `authKey` lives strictly outside SQLite/PostgreSQL, DB backups, exports, API responses, and git (`DeviceSecretStore` `chmod 600` keyfile on `sync_server`; Android Keystore AES-256-GCM `SecureTokenStore` on `android_app`).

---

## 3. Capability Comparison (`HK13_XXXX` vs. Helio Strap)

| Domain | `HK13_XXXX` | Amazfit Helio Strap (`stuttgartw`) |
| :--- | :--- | :--- |
| **Heart Rate** | 5-min (`288/day`) | **1-sec (1 Hz)** (`0x55`/`0x57`), **1-min** (`0x01`), Live `0x2A37`, RHR (`0x3A`), Max HR (`0x3D`), Recovery HR (`0x46`) |
| **Activity / Steps** | 15-min (`96/day`) | **1-min** (`0x01`, steps/intensity/wear/charging/sleep), Realtime Mod `22`, **PAI** (`0x0D`) |
| **SpO2** | Hourly min/max | **5-min at rest** (`0x25`) + **Overnight OSA / Sleep Apnea** (`0x26`/`0x27`/`0x4A`) |
| **Stress** | 30-min (`48/day`) | **1-min** (`0x13`) + spot (`0x12`) |
| **HRV** | 30-min (`48/day`) | **Overnight RMSSD** (`0x49`) + **Overnight SDNN** (`0x4E`) |
| **Sleep** | `0x27` stages + naps | `0x48` stages/naps + **Overnight Respiratory Rate** (`0x38`/`0x39`) + sleep plan (`0x42`) |
| **Skin Temperature** | *(Unsupported)* | **1-min continuous wrist temp** (`0x2E`, °C) + 80s blocks (`0x30`) |
| **Workouts** | App-started `0x77`/`0x78` | **Auto-detected & on-strap workouts** (`0x05`/`0x06`/`0x3B` Training Effect/`0x46`) |
| **Readiness & AFib** | Host Energy Score | **BioCharge / Readiness** (Mod `73`), **PAI** (`0x0D`), **PPG AFib** (`0x11`) |
| **Controls** | 4 switches + Find/Notify | **29 `HEALTH` settings** (Mod `10`), **Alarms** (Mod `15`), **Profile** (Mod `23`), **Custom Vibrate** (Mod `24`) |

---

## 4. Implementation Epics

| Epic | Milestone | Scope | Link |
| --- | --- | --- | --- |
| **Epic 23** | Phase 0 (Investigation & Spec) | Decode remaining overnight/daily GDSP streams & control writes; publish clean-room `docs/amazfit_helio_strap_spec.md` & golden fixtures | [`epics/epic-23-helio-strap-protocol-and-decoders/`](../epics/epic-23-helio-strap-protocol-and-decoders/README.md) |
| **Epic 24** | Milestone 1 (`core/` + `sync_server/` + `cli/`) | `WearableDriverRegistry`, `DeviceSecretStore`, `QcWirelessHk13Driver`, `ZeppHelioStrapDriver` (canonical rollups), per-device cadence, CLI & Docker secrets | [`epics/epic-24-helio-strap-core-driver-and-sync-server/`](../epics/epic-24-helio-strap-core-driver-and-sync-server/README.md) |
| **Epic 25** | Milestone 2 (`core/` + `health-coach`) | Additive high-res & new-biometric ORM tables, auto-workout ingest, adaptive 1m/5m queries & `health-coach` report | [`epics/epic-25-helio-strap-high-res-schema-and-analytics/`](../epics/epic-25-helio-strap-high-res-schema-and-analytics/README.md) |
| **Epic 26** | Milestone 2 (`web_dashboard/`) | Capability-driven `/device` settings & alarms UI, 1-min zoomable intraday charts, Skin Temp / Resp Rate / PAI / BioCharge / Auto-Workout views | [`epics/epic-26-helio-strap-web-dashboard/`](../epics/epic-26-helio-strap-web-dashboard/README.md) |
| **Epic 27** | Milestone 2 (`android_app/`) | Pure-Kotlin `ZeppHelioDriver` + Keystore `authKey`, Room + mobile sync, `0x2A37` 1 Hz live cardio HR, Settings & Charts UI | [`epics/epic-27-helio-strap-android-companion/`](../epics/epic-27-helio-strap-android-companion/README.md) |
