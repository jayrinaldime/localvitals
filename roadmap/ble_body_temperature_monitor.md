# Feature: Bluetooth Real-Time Body Temperature Monitor Support

> **Status:** Planned (hardware already owned; BLE service/protocol discovery pending)  
> **Target Components:** `core/` (BLE driver + shared DB) + `sync_server/` + `cli/` (`watchctl`) + `web_dashboard/` + `android_app/` + `watch-health` skill  
> **Related Roadmap:** [`ble_spo2_sensor.md`](./ble_spo2_sensor.md) · [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md) · [`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md) · [`satellite_ble_scanners.md`](./satellite_ble_scanners.md) · [`home_assistant_integration.md`](./home_assistant_integration.md) · [`medication_reminders.md`](./medication_reminders.md) · [`android_mobile_app.md`](./done/android_mobile_app.md)

---

## Problem Statement

`HK13_XXXX` does not provide continuous clinical-grade body temperature monitoring, and during a fever, occasional manual thermometer checks miss sudden temperature spikes, overnight trends, and how quickly temperature responds to rest or fever-reducing medication. A dedicated **Bluetooth real-time body temperature monitor** is already owned and streams updated body temperature every few seconds, but today there is no way to capture, store, or alert on its live readings in the local-first health platform.

---

## Goal

Add direct, local-first **Bluetooth Low Energy (BLE)** support for a **real-time continuous body temperature monitor** so live temperature readings (updating every few seconds) stream into the shared database (`core/`), power real-time fever alerts in `web_dashboard`, `android_app`, and Home Assistant, overlay on the 24h health timeline, and inform `watch-health` insights—with zero cloud dependency.

---

## Planned Capabilities

1. **BLE Protocol Discovery & Pluggable Device Driver (`core/`):**
   - Support the standard **Bluetooth SIG Health Thermometer Service (`0x1809`)**:
     - Temperature Measurement (`0x2A1C`, IEEE-11073 FLOAT in `°C` / `°F`, optional timestamp, and Temperature Type)
     - Intermediate Temperature (`0x2A1E`, real-time rapid updates every few seconds while monitoring)
     - Temperature Type (`0x2A1D`, e.g., armpit/axillary, body, ear, forehead) & Measurement Interval (`0x2A21`)
   - Support a pluggable **vendor-specific GATT / BLE advertisement adapter** layer in case the owned thermometer streams real-time updates over proprietary GATT notifications or passive BLE manufacturer/service data broadcasts.
   - Parse, normalize to canonical **`°C`** (rendering `°C` or `°F` per user profile unit preference), and validate with Pydantic v2: **temperature**, **measurement timestamp**, **sensor contact / stabilization flags**, and **battery level (`0x180F`)** when exposed.
2. **Continuous Fever Session Storage (`core/`):**
   - Store continuous temperature sessions and timestamped samples in the shared SQLAlchemy database with strict deduplication (`(user_id, source_device_mac, measured_ts_utc)`) and clear provenance (`device_type = "ble_temp_monitor"`).
   - Handle high-frequency updates (every few seconds) cleanly—streaming live ticks to the UI/MQTT while persisting raw or throttled/rolled-up points so long overnight fever sessions stay fast and compact.
3. **Real-Time Streaming, Fever Alerts & Mobile Capture (`sync_server/`, `cli/`, `android_app/`):**
   - **`sync_server/` (and future `satellite_ble_scanners`):** Detect when the thermometer turns on at home, subscribe/listen automatically for real-time temperature updates every few seconds, persist readings, and publish live temperature + fever state to **Home Assistant MQTT** for automated high-fever alerts or caregiver notifications.
   - **`android_app/` & `cli/` (`watchctl`):** Support pairing, bedside/away-from-home live temperature display updating every few seconds, and configurable local alerts (threshold crossing and rapid temperature rise).
4. **Dashboard Visualization & AI Insights (`web_dashboard/` & `watch-health`):**
   - Display a **live temperature readout** with clinical status bands (normal / elevated / fever / high fever) during active monitoring, plus a continuous temperature curve overlaid on the **24h synchronized timeline** alongside watch HR, Sleep, `daily_notes`, and medication doses ([`medication_reminders.md`](./medication_reminders.md)).
   - Summarize fever episodes (peak temperature, duration above threshold, post-medication cooling trend) and expose device status, battery, and profile assignment controls on `/device`.
   - Include active fever readings and recent temperature history in `/api/v1/health-report` so the `watch-health` skill can account for fever/illness when interpreting elevated HR, lower HRV, or disrupted sleep.

---

## Open Design Questions

- **Exact Device Protocol:** Run a BLE advertisement and GATT service/characteristic scan against the owned body temperature monitor to confirm whether it uses standard `0x1809` (`0x2A1C` / `0x2A1E`), passive BLE broadcasts, or a vendor-specific notify protocol (keeping real MAC/device names out of tracked repo files).
- **Live Tick vs. DB Storage Granularity:** Because the thermometer updates every few seconds, decide whether to store every raw tick during an active fever session or persist at a configurable cadence (e.g., every 15–60 s or on `>= 0.05 °C` change) while still streaming every update live to the dashboard and Home Assistant.
- **Multi-User Attribution:** For a shared household fever thermometer, decide how to quickly assign an active monitoring session to the right family member (`user_profiles_and_device_ownership.md`) from `web_dashboard`, `android_app`, or Home Assistant.
- **Fever Thresholds & Alert Hysteresis:** Define configurable per-profile thresholds (e.g., elevated `>= 37.5 °C`, fever `>= 38.0 °C`, high fever `>= 39.0 °C`) and alert cooldown/hysteresis rules to prevent repeated notifications from minor sensor fluctuations.
