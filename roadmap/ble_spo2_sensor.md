# Feature: Bluetooth SpO2 (Pulse Oximeter) Sensor Support

> **Status:** Planned (hardware already owned; BLE service/protocol discovery pending)  
> **Target Components:** `core/` (BLE driver + shared DB) + `sync_server/` + `cli/` (`watchctl`) + `web_dashboard/` + `android_app/` + `watch-health` skill  
> **Related Roadmap:** [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md) · [`ble_body_weight_scale.md`](./done/ble_body_weight_scale.md) · [`ble_blood_glucose_monitor.md`](./ble_blood_glucose_monitor.md) · [`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md) · [`satellite_ble_scanners.md`](./satellite_ble_scanners.md) · [`android_mobile_app.md`](./done/android_mobile_app.md)

---

## Problem Statement

While `HK13_XXXX` captures hourly and manual wrist-based SpO2 (`0x2A` / `0x49`), wrist PPG is sensitive to motion, fit, and perfusion. A dedicated home **Bluetooth fingertip/ring SpO2 pulse oximeter** provides higher-accuracy spot checks and continuous oxygenation sessions, but today there is no way to automatically ingest its readings into the local-first platform.

---

## Goal

Add direct, local-first **Bluetooth Low Energy (BLE)** support for an external **SpO2 pulse oximeter** so spot-check and continuous oxygen saturation readings sync automatically into the shared database (`core/`), appear alongside watch telemetry in `web_dashboard` and `android_app`, and inform `watch-health` insights—with zero cloud dependency.

---

## Planned Capabilities

1. **BLE Protocol Discovery & Pluggable Device Driver (`core/`):**
   - Support the standard **Bluetooth SIG Pulse Oximeter Service (`0x1822`)**:
     - PLX Spot-Check Measurement (`0x2A5E`)
     - PLX Continuous Measurement (`0x2A5F`)
     - PLX Features (`0x2A60`) & Record Access Control Point / RACP (`0x2A52`) for stored history sync
   - Support a pluggable **vendor-specific GATT adapter** layer in case the owned home oximeter uses a proprietary notify protocol (e.g., common fingertip/ring oximeter streaming formats) discovered via BLE inspection.
   - Parse and validate readings with Pydantic v2: **SpO2 (%)**, **Pulse Rate (bpm)**, **Perfusion Index (PI %)** when available, **signal quality / status flags**, and **measurement timestamp**.
2. **Unified Storage with Source Provenance (`core/`):**
   - Store spot-check readings and continuous oximetry sessions in the shared SQLAlchemy database with strict deduplication (`(user_id, source_device_mac, measured_ts_utc)`) and clear provenance (`device_type = "ble_spo2_sensor"` vs. watch SpO2).
   - Never overwrite watch `spo2_hourly` / `point_measurements`; keep external oximeter data distinguishable so users can compare or prioritize medical-grade readings.
3. **Automatic Sync & Live Capture (`sync_server/`, `cli/`, `android_app/`):**
   - **`sync_server/` (and future `satellite_ble_scanners`):** Detect the oximeter when powered on at home, connect/subscribe automatically, capture live or stored readings, and publish latest SpO2 / Pulse / PI to Home Assistant via MQTT.
   - **`cli/` (`watchctl`) & `android_app/`:** Support pairing, live streaming readout during a spot check or session, and manual history sync away from home.
4. **Dashboard Visualization & AI Skill Integration (`web_dashboard/` & `watch-health`):**
   - Display external SpO2 spot checks and continuous sessions on the **24h synchronized timeline** alongside watch HR, watch SpO2, Sleep, and `daily_notes` (including overnight desaturation dips if worn during sleep).
   - Show device status, battery level (`0x180F` if supported), and pairing/assignment controls on `/device`.
   - Expose external SpO2 readings with source attribution via `/api/v1/health-report` so the `watch-health` skill can reference dedicated oximeter readings with higher confidence.

---

## Open Design Questions

- **Exact Device Protocol:** Run a quick BLE GATT service/characteristic scan against the owned home SpO2 sensor to confirm whether it exposes standard `0x1822` or a vendor-specific GATT service (keeping real MAC/device names out of tracked repo files).
- **Continuous Session Storage:** Decide whether high-frequency (1 Hz) continuous oximetry sessions should be stored in a dedicated `spo2_sessions` / `spo2_samples` table or downsampled (e.g., 1-minute min/avg/max + desaturation events) alongside raw spot checks.
- **Multi-User Attribution:** For a shared household pulse oximeter, decide how to assign a reading to the right profile (`user_profiles_and_device_ownership.md`)—e.g., default owner with quick reassignment in `web_dashboard`/`android_app`, or explicit user selection when starting a live reading.
