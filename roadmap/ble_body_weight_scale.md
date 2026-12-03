# Feature: Bluetooth Smart Scale (Body Weight & Composition) Support

> **Status:** Planned (hardware already owned; BLE advertisement/GATT protocol discovery pending)  
> **Target Components:** `core/` (BLE driver + shared DB) + `sync_server/` + `cli/` (`watchctl`) + `web_dashboard/` + `android_app/` + `watch-health` skill  
> **Related Roadmap:** [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) · [`ble_spo2_sensor.md`](./ble_spo2_sensor.md) · [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md) · [`ble_blood_glucose_monitor.md`](./ble_blood_glucose_monitor.md) · [`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md) · [`measurement_reminders.md`](./measurement_reminders.md)

---

## Problem Statement

Weighing yourself daily is a foundational health habit, and a **Bluetooth body weight scale** is already available at home. Without direct BLE ingestion, weight and body composition measurements either stay trapped in a proprietary vendor app or require manual entry into the dashboard.

---

## Goal

Add direct, local-first **BLE** support for an external **Bluetooth body weight / smart scale** so stepping on the scale automatically records stabilized weight (and body composition metrics if supported) into `body_weight_logs` (`core/`), updating dashboard trends, 3D body visualization, reminders, Home Assistant, and `watch-health`.

---

## Planned Capabilities

1. **BLE Passive Advertisement & GATT Driver (`core/`):**
   - Support standard **Bluetooth SIG Weight Scale Service (`0x181D` / Weight Measurement `0x2A9D`)** and **Body Composition Service (`0x181B` / Body Composition Measurement `0x2A9C`)**.
   - Support **passive BLE advertisement decoding** (manufacturer data / service data broadcasts) and vendor-specific GATT protocols, since many home smart scales broadcast live and stabilized weight + bioelectrical impedance (BIA) frames without establishing a GATT connection.
   - Filter out unstable intermediate readings and commit only **stabilized** measurements (with unit normalization to canonical `kg` and impedance in `Ω` when present).
2. **Body Composition Calculation & Storage (`core/`):**
   - Ingest readings into the existing `body_weight_logs` table ([`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md), implemented in `D-019` with `source = "ble_scale"` already supported in the schema `CHECK` constraint), optionally extending it with `source_device_mac` when BLE scale ingestion is added.
   - Store scale-reported or locally computed body composition metrics when impedance/profile metadata (height from `body_height_logs`/`users.height_cm`, age from `users.birth_year`, `users.sex` — all now persisted in `core/`) are available: **BMI**, **body fat %**, **lean/muscle mass**, **water %**, **bone mass**, and **BMR**—all computed 100% locally.
   - Deduplicate repeated stabilized broadcasts from the same weigh-in event (e.g., collapsing identical/near-identical broadcasts within a short settle window).
3. **Zero-Friction Home Capture (`sync_server/`, `satellite_ble_scanners/`, `android_app/`, `cli/`):**
   - **`sync_server/` (and future bathroom-area `satellite_ble_scanners`):** Passively capture weigh-ins in the background whenever someone steps on the scale—no phone required—and publish latest weight/body composition to Home Assistant MQTT.
   - **`android_app/` & `cli/` (`watchctl`):** Allow live weigh-in capture directly on mobile/CLI when out of range of the home server.
   - Automatically mark weight reminders in [`measurement_reminders.md`](./measurement_reminders.md) as completed when a weigh-in is recorded.
4. **Multi-User Attribution & Downstream Integration (`web_dashboard/`, `watch-health`):**
   - Support household multi-user recognition ([`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md)): auto-assign weigh-ins to the matching user profile by expected weight range (with an "Unassigned / Confirm User" inbox when two profiles overlap or a guest steps on the scale).
   - Feed synced weights directly into rolling 7-day / 30-day moving averages, gym/calorie balance views, and [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md).
   - Expose synced weight and composition trends to the `watch-health` skill via `/api/v1/health-report`.

---

## Open Design Questions

- **Exact Scale Protocol:** Capture BLE advertisements and GATT services from the owned home scale during a weigh-in to confirm whether it uses standard `0x181D`/`0x181B`, unencrypted manufacturer-data broadcasts, or a vendor-specific protocol (keeping real MAC/device names out of tracked files).
- **Broadcast Deduplication Window:** Determine the right settle window (e.g., 30–60 seconds) so a scale broadcasting its final stabilized weight multiple times creates exactly one `body_weight_logs` entry without suppressing back-to-back weigh-ins by different household members.
- **RF Coverage:** If the scale lives in a bathroom far from the Linux home server, evaluate pairing it with a nearby [`satellite_ble_scanners.md`](./satellite_ble_scanners.md) proxy or capturing via `android_app`.
