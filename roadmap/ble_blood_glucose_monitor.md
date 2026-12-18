# Feature: Bluetooth Blood Glucose Monitor (BGM) Support

> **Status:** Planned (hardware selection in progress — evaluating BLE-capable blood glucose monitors)  
> **Target Components:** `core/` (BLE driver + shared DB) + `sync_server/` + `cli/` (`watchctl`) + `web_dashboard/` + `android_app/` + `watch-health` skill  
> **Related Roadmap:** [`blood_glucose_and_cgm.md`](./blood_glucose_and_cgm.md) · [`done/diet_and_calorie_tracking.md`](./done/diet_and_calorie_tracking.md) · [`ble_spo2_sensor.md`](./ble_spo2_sensor.md) · [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md) · [`ble_body_weight_scale.md`](./done/ble_body_weight_scale.md) · [`measurement_reminders.md`](./measurement_reminders.md)

---

## Problem Statement

`HK13_XXXX` does not have a real blood glucose sensor ([`prd.md`](../prd.md) Section 3.2), and [`blood_glucose_and_cgm.md`](./blood_glucose_and_cgm.md) defines the storage and analytics for finger-prick and CGM glucose data. Manually entering every finger-prick reading adds friction; a **Bluetooth-enabled Blood Glucose Monitor (BGM)** will allow automatic, error-free local sync of capillary glucose readings directly into the platform.

---

## Goal

Select a local-friendly **Bluetooth Blood Glucose Monitor** and implement direct, local-first **BLE** ingestion into `glucose_readings` (`core/`), supporting incremental history sync, meal/context tags, 24h timeline correlation, and `watch-health` insights—with zero vendor cloud lock-in.

---

## Hardware Selection Criteria (Pre-Implementation)

Before purchasing and integrating a Bluetooth BGM, prioritize meters that support open, local-first BLE access:
- **Standard Bluetooth SIG Glucose Profile (`0x1808`):** Prefer meters that implement the standard GATT Glucose Service (`0x1808`) and Record Access Control Point (`0x2A52`) without proprietary cloud-only encryption or mandatory account activation.
- **Standard BLE Bonding:** Compatible with standard Linux BlueZ (`sync_server`) and Android (`android_app`) BLE pairing (PIN/Passkey or Just Works) without requiring a proprietary mobile SDK.
- **On-Device Memory & Timestamps:** Stores historical readings with timestamps and sequence numbers so incremental sync works reliably even when testing away from home.
- **Test Strip Availability & Cost:** Practical ongoing strip availability locally.

---

## Planned Capabilities

1. **Standard Bluetooth SIG Glucose Service (`0x1808`) Driver (`core/`):**
   - Implement the standard GATT Glucose Profile:
     - Glucose Measurement (`0x2A18`, IEEE-11073 SFLOAT parsing for `kg/L` → `mg/dL` or `mol/L` → `mmol/L`, sequence number, base time + time offset, sample type/location, sensor status annunciation)
     - Glucose Measurement Context (`0x2A34`, optional carbohydrate/meal flags: `fasting`, `pre_meal`, `post_meal`, `bedtime`, exercise, medication)
     - Glucose Feature (`0x2A51`)
     - Record Access Control Point / RACP (`0x2A52`) to query record counts and pull only **new records greater than the last synced sequence number**
   - Support an extensible **vendor-specific GATT adapter** if the chosen meter exposes custom characteristics alongside or instead of `0x1808`.
2. **Canonical Storage & Deduplication (`core/`):**
   - Ingest readings into the shared `glucose_readings` table planned in [`blood_glucose_and_cgm.md`](./blood_glucose_and_cgm.md) with `source_type = "finger_prick"`, `source = "ble_bgm"`, `source_device_mac`, and `sequence_number`.
   - Enforce schema-level deduplication (`(user_id, source_device_mac, sequence_number, measured_ts_utc)`) so repeated RACP syncs never create duplicates.
   - Allow editing/adding meal context tags and notes after sync in `web_dashboard` and `android_app` if the meter itself does not tag meal context.
3. **Automatic Sync & Mobile/Home Capture (`sync_server/`, `cli/`, `android_app/`):**
   - **`sync_server/` (and future `satellite_ble_scanners`):** Automatically connect and pull new RACP records when the meter wakes up at home after a test, and publish latest reading/timestamp to Home Assistant MQTT.
   - **`android_app/` & `cli/` (`watchctl`):** Handle BLE bonding/pairing and instant sync right after a finger-prick test when away from home.
   - Automatically mark scheduled glucose test reminders in [`measurement_reminders.md`](./measurement_reminders.md) as completed.
4. **Timeline Correlation & AI Insights (`web_dashboard/` & `watch-health`):**
   - Overlay synced BGM readings on the **24h synchronized timeline** alongside meals ([`done/diet_and_calorie_tracking.md`](./done/diet_and_calorie_tracking.md)), workouts, sleep, HR, stress, and `daily_notes`.
   - Compute fasting vs. post-meal summaries, target-range percentages, and trends in `web_dashboard` and expose them via `/api/v1/health-report` for `watch-health` (clearly labeled informational only, not for clinical dosing decisions).

---

## Open Design Questions

- **Target Meter Model:** Finalize which BLE blood glucose monitor to purchase based on confirmed `0x1808` standard GATT support and local strip availability (e.g., Contour Next One / Accu-Chek Guide / CareSens / similar `0x1808`-compliant meters).
- **BLE Bonding on Linux BlueZ:** Many `0x1808` glucose meters mandate encrypted BLE bonding (Just Works or 6-digit passkey); design a clean one-time pairing workflow for `sync_server` / `watchctl` and `android_app`.
- **Unit & Timezone Handling:** Confirm canonical DB storage unit (`mg/dL` vs. `mmol/L`) and how to handle meter clock offset (`0x2A18` time-offset field + optional `0x1805` Current Time sync).
