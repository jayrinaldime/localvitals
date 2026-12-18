# Feature: Body Measurements, Weight & Blood Pressure Tracking

> **Status:** In Progress — Manual dated Body Weight & Height tracking implemented (`D-019`); circumference measurements & blood pressure logging remain planned  
> **Target Components:** `core/` (shared DB) + `web_dashboard/` + `cli/` + `watch-health` skill + future `android_app/`  
> **Related Roadmap:** [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md) · [`ble_body_weight_scale.md`](./ble_body_weight_scale.md) · [`ble_body_tape_measure.md`](./done/ble_body_tape_measure.md) · [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) · [`android_mobile_app.md`](./done/android_mobile_app.md) · [`done/gym_workout_tracking.md`](./done/gym_workout_tracking.md) · [`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md)

---

## Problem Statement

`HK13_XXXX` captures continuous heart rate, sleep, steps, SpO2, stress, and HRV, but does not measure body composition or real blood pressure (`prd.md` Section 3.2 explicitly excludes fabricated watch BP/One-Key readings). To get a complete personal health and fitness picture—especially alongside gym progression—these metrics need first-class storage and visualization from real external sources.

---

## Goal

Add first-class, local-first tracking for **body weight**, **body measurements**, and **real blood pressure readings** across the shared database, Android mobile app, web dashboard, and `watch-health` skill.

---

## Implemented (`D-019` — Manual Body Weight & Height)

- **Shared Schema (`core/`):** Added user-owned `body_weight_logs` (canonical `weight_kg`, optional `body_fat_pct`, `source`, `notes`) and `body_height_logs` (canonical `height_cm`, `source`, `notes`), auto-synced with `users.height_cm`, registered in `EXPORTABLE_TABLES`, and included in `get_sync_version_token`.
- **Analytics & Reports (`core.queries.body`, `core.queries.report`):** Computes latest weight/height, BMI & WHO category, 30-day weight delta, total height delta, and 7-day rolling weight averages; exposes `body_metrics` alongside profile `age_years`/`birth_year`/`sex` in `build_health_report`.
- **Web Dashboard (`web_dashboard/`):** Added `/api/v1/body/{summary,weight,height}` REST endpoints, a dedicated unit-aware (`metric` `kg`/`cm` and `imperial` `lb`/`ft'in"`) **`/body`** page with KPI cards, Weight Trend & Height History ECharts visualizations, and inline edit/delete forms, plus Birth Year (Age) & Sex fields in the Profile editor.
- **CLI & `watch-health` Skill:** Added `watchctl [--user SLUG] body weight|height add|list|delete` and `watch_api.py body summary|weight|height`, updating `SKILL.md` and `watch_reference.md` so the AI advisor incorporates weight, height, BMI, and age context.

---

## Remaining Planned Capabilities

1. **Body Measurements Logging (Planned):**
   - Track circumference measurements over time (e.g., waist, chest, shoulders, neck, biceps, forearms, hips, thighs, calves) with consistent units and optional notes.
   - Show delta comparisons over time (e.g., 30-day / 90-day change) to complement gym strength & physique progress and feed the 3D body view.
2. **Blood Pressure Logging — Real External Readings Only (Planned):**
   - Record timestamped **Systolic (SBP)**, **Diastolic (DBP)**, and **Pulse** readings taken from a dedicated external blood pressure monitor/cuff, with optional metadata (left/right arm, seated/resting posture, medication/context notes).
   - Classify readings against standard clinical BP ranges and plot trends over time alongside resting HR, stress, and sleep in `web_dashboard` and `android_app`.
   - *(Automatic BLE ingestion from external cuffs, smart scales, and smart body tape measures is tracked in dedicated roadmap specs: [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md), [`ble_body_weight_scale.md`](./ble_body_weight_scale.md), and [`ble_body_tape_measure.md`](./done/ble_body_tape_measure.md).)*
3. **Android Mobile Entry & Extended Analytics (Planned):**
   - Add quick weight, body measurement, and blood pressure entry in `android_app`, and overlay weight/BP trends with gym training volume.

---

## Open Design Questions

- **Schema Design (`core/`):** `body_weight_logs` and `body_height_logs` are implemented (`D-019`); remaining tables (`body_measurements`, `blood_pressure_readings`) will follow the same canonical-metric + per-profile pattern (`cm`, `mmHg`).
- **External BLE Devices:** Whether to add support later for standard GATT Weight Scale (`0x181D`) and Blood Pressure (`0x1810`) devices in `android_app` / `core`.
