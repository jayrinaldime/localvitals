# Feature: Body Measurements, Weight & Blood Pressure Tracking

> **Status:** Planned  
> **Target Components:** `core/` (shared DB) + `android_app/` + `web_dashboard/` + `watch-health` skill  
> **Related Roadmap:** [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md) · [`ble_body_weight_scale.md`](./ble_body_weight_scale.md) · [`ble_body_tape_measure.md`](./ble_body_tape_measure.md) · [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) · [`android_mobile_app.md`](./android_mobile_app.md) · [`gym_workout_tracking.md`](./gym_workout_tracking.md) · [`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md)

---

## Problem Statement

`HK13_XXXX` captures continuous heart rate, sleep, steps, SpO2, stress, and HRV, but does not measure body composition or real blood pressure (`prd.md` Section 3.2 explicitly excludes fabricated watch BP/One-Key readings). To get a complete personal health and fitness picture—especially alongside gym progression—these metrics need first-class storage and visualization from real external sources.

---

## Goal

Add first-class, local-first tracking for **body weight**, **body measurements**, and **real blood pressure readings** across the shared database, Android mobile app, web dashboard, and `watch-health` skill.

---

## Planned Capabilities

1. **Body Weight & Composition Logging:**
   - Record dated weight entries (kg/lb) and optional body composition fields (e.g., body fat %, lean mass, BMI) from either `android_app` or `web_dashboard`.
   - Visualize weight trends (daily readings + rolling 7-day / 30-day moving averages) alongside activity and gym training volume.
2. **Body Measurements Logging:**
   - Track circumference measurements over time (e.g., waist, chest, shoulders, neck, biceps, forearms, hips, thighs, calves) with consistent units and optional notes.
   - Show delta comparisons over time (e.g., 30-day / 90-day change) to complement gym strength & physique progress.
3. **Blood Pressure Logging (Real External Readings Only):**
   - Record timestamped **Systolic (SBP)**, **Diastolic (DBP)**, and **Pulse** readings taken from a dedicated external blood pressure monitor/cuff, with optional metadata (left/right arm, seated/resting posture, medication/context notes).
   - Classify readings against standard clinical BP ranges and plot trends over time alongside resting HR, stress, and sleep in `web_dashboard` and `android_app`.
   - *(Automatic BLE ingestion from external cuffs, smart scales, and smart body tape measures is tracked in dedicated roadmap specs: [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md), [`ble_body_weight_scale.md`](./ble_body_weight_scale.md), and [`ble_body_tape_measure.md`](./ble_body_tape_measure.md).)*
4. **Holistic Skill & Analytics Integration:**
   - Store all metrics in the shared SQLAlchemy database (`core/`), include them in `watchctl export`, and expose them via the backend API so the `watch-health` skill can factor weight, body trends, and blood pressure into wellness insights and workout recommendations.

---

## Open Design Questions

- **Schema Design (`core/`):** Dedicated tables (`body_weight_logs`, `body_measurements`, `blood_pressure_readings`) with timestamped entries and unit normalization (storing canonical metric units like `kg`, `cm`, `mmHg` with display unit preferences).
- **External BLE Devices:** Whether to add support later for standard GATT Weight Scale (`0x181D`) and Blood Pressure (`0x1810`) devices in `android_app` / `core`.
