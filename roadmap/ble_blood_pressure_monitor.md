# Feature: Bluetooth Blood Pressure Monitor Support

> **Status:** Planned (hardware already owned; BLE service/protocol discovery pending)  
> **Target Components:** `core/` (BLE driver + shared DB) + `sync_server/` + `cli/` (`watchctl`) + `web_dashboard/` + `android_app/` + `watch-health` skill  
> **Related Roadmap:** [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`ble_spo2_sensor.md`](./ble_spo2_sensor.md) · [`ble_body_weight_scale.md`](./done/ble_body_weight_scale.md) · [`ble_blood_glucose_monitor.md`](./ble_blood_glucose_monitor.md) · [`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md) · [`measurement_reminders.md`](./measurement_reminders.md)

---

## Problem Statement

`HK13_XXXX` does not measure real blood pressure (`prd.md` Section 3.2), and manually typing every systolic, diastolic, and pulse reading from an external cuff is tedious and error-prone. A dedicated home **Bluetooth blood pressure monitor** already exists and should sync measurements directly into the local-first health platform without relying on a vendor cloud app.

---

## Goal

Add direct, local-first **BLE** integration for an external **Bluetooth blood pressure monitor (cuff)** so every measurement syncs automatically into `blood_pressure_readings` (`core/`), visualizes cleanly in `web_dashboard` and `android_app`, and integrates with `watch-health` and Home Assistant.

---

## Planned Capabilities

1. **BLE Protocol Discovery & Pluggable Device Driver (`core/`):**
   - Support the standard **Bluetooth SIG Blood Pressure Service (`0x1810`)**:
     - Blood Pressure Measurement (`0x2A35`, IEEE-11073 SFLOAT parsing for Systolic, Diastolic, MAP, Pulse Rate, Timestamp, User ID, and Measurement Status flags)
     - Intermediate Cuff Pressure (`0x2A36`, optional live inflation readout)
     - Blood Pressure Feature (`0x2A49`)
     - Current Time Service (`0x1805`) synchronization so cuff timestamps stay accurate
   - Support a pluggable **vendor-specific GATT adapter** (and BLE bonding/pairing flow if the cuff requires encrypted GATT) in case the owned monitor uses a proprietary protocol.
   - Capture cuff clinical flags when provided: **irregular heartbeat detection**, **body movement**, **cuff fit**, and **measurement position**.
2. **Seamless Storage & Deduplication (`core/`):**
   - Ingest readings directly into the shared `blood_pressure_readings` table planned in [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md), storing canonical `mmHg` and `bpm` values with `source = "ble_bp_monitor"` and `source_device_mac`.
   - Enforce schema-level deduplication (`(user_id, source_device_mac, measured_ts_utc)`) so multi-reading cuff memory dumps never create duplicate rows.
   - Allow optional post-sync context annotations in `web_dashboard` / `android_app` (arm, posture, resting state, medication/context notes).
3. **Automatic Home Sync & Mobile Pairing (`sync_server/`, `cli/`, `android_app/`):**
   - **`sync_server/` (and future `satellite_ble_scanners`):** Listen for the cuff waking up after a measurement, connect/indicate `0x2A35`, pull any queued readings, and publish latest SBP/DBP/Pulse to Home Assistant MQTT.
   - **`android_app/` & `cli/` (`watchctl`):** Support initial BLE bonding/pairing, manual sync, and on-the-go capture when away from home.
   - Automatically mark matching blood pressure reminders in [`measurement_reminders.md`](./measurement_reminders.md) as completed once a BLE reading arrives.
4. **Visualization & AI Insights (`web_dashboard/` & `watch-health`):**
   - Plot synced SBP/DBP/MAP/Pulse trends, clinical range classifications, morning-vs-evening averages, and correlations against resting HR, sleep, stress, and medications.
   - Show cuff status, battery level (`0x180F`), and multi-user slot mapping on `/device`.
   - Include synced BP trends and flagged irregular-heartbeat events in `/api/v1/health-report` for `watch-health`.

---

## Open Design Questions

- **Exact Device Protocol & Pairing/Bonding:** Inspect the owned home BP monitor's BLE advertisements and GATT services to determine whether it uses standard `0x1810`, requires BLE bonding/PIN pairing on Linux BlueZ (`sync_server`) / Android, or uses a vendor-specific protocol.
- **Multi-User Cuff Slots (`User ID` Field):** Many BP monitors have a physical User 1 / User 2 switch encoded in the `0x2A35` payload; decide how to map cuff user slots directly to server profiles (`user_profiles_and_device_ownership.md`).
- **Clock Drift Handling:** If the cuff lacks a set clock or loses time on battery swap, decide how `sync_server` / `android_app` should sync `0x1805` Current Time and flag/correct invalid timestamps.
