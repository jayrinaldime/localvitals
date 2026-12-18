# Feature: Body Measurements, Weight & Blood Pressure Tracking

> **Status:** In Progress — Body Weight & Height (`D-019`), Smart Scale (`D-027`–`D-029`), and Body Tape Circumference Measurements (`D-030`) implemented; external Blood Pressure logging remains planned  
> **Target Components:** `core/` (shared DB) + `web_dashboard/` + `android_app/` + `cli/` + `watch-health` skill  
> **Related Roadmap:** [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md) · [`ble_body_weight_scale.md`](./done/ble_body_weight_scale.md) · [`ble_body_tape_measure.md`](./done/ble_body_tape_measure.md) · [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) · [`android_mobile_app.md`](./done/android_mobile_app.md) · [`done/gym_workout_tracking.md`](./done/gym_workout_tracking.md) · [`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md)

---

## Problem Statement

`HK13_XXXX` captures continuous heart rate, sleep, steps, SpO2, stress, and HRV, but does not measure body composition or real blood pressure (`prd.md` Section 3.2 explicitly excludes fabricated watch BP/One-Key readings). To get a complete personal health and fitness picture—especially alongside gym progression—these metrics need first-class storage and visualization from real external sources.

---

## Goal

Add first-class, local-first tracking for **body weight**, **body measurements**, and **real blood pressure readings** across the shared database, Android mobile app, web dashboard, and `watch-health` skill.

---

## Implemented (`D-019` Weight/Height, `D-027`–`D-029` Smart Scale & `D-030` Body Tape)

- **Shared Schema & Analytics (`core/`):** Added user-owned `body_weight_logs` (with 14 hardware + 9 derived Omron `KRD-703T` metrics), `body_height_logs`, and `body_measurements` (11 body-part circumferences, `WHtR`, `WHR`, Navy body fat %, and limb symmetry), all exported and synced via `mobile_sync`.
- **Web Dashboard & Android (`web_dashboard/`, `android_app/`):** Full `/body` and Android `Body` tab support for manual weight/height, Omron smart scale weigh-ins & rating badges, and Renpho `R-Y002` BLE / manual tape circumference logging.
- **CLI & `watch-health` Skill:** Added `watchctl [--user SLUG] body weight|height|tape` and `watch_api.py body summary|weight|height|measurements`, updating `SKILL.md` and `watch_reference.md` so the AI advisor incorporates weight, height, BMI, scale composition, and tape measurements.

---

## Remaining Planned Capabilities

1. **Blood Pressure Logging — Real External Readings Only (Planned):**
   - Record timestamped **Systolic (SBP)**, **Diastolic (DBP)**, and **Pulse** readings taken from a dedicated external blood pressure monitor/cuff, with optional metadata (left/right arm, seated/resting posture, medication/context notes).
   - Classify readings against standard clinical BP ranges and plot trends over time alongside resting HR, stress, and sleep in `web_dashboard` and `android_app`.
   - *(Automatic BLE ingestion from external cuffs is tracked in [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md).)*

---

## Open Design Questions

- **Schema Design (`core/`):** `body_weight_logs` and `body_height_logs` are implemented (`D-019`); remaining tables (`body_measurements`, `blood_pressure_readings`) will follow the same canonical-metric + per-profile pattern (`cm`, `mmHg`).
- **External BLE Devices:** Whether to add support later for standard GATT Weight Scale (`0x181D`) and Blood Pressure (`0x1810`) devices in `android_app` / `core`.
