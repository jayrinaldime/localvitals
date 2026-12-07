# Feature: Blood Glucose (Finger-Prick BGM & Continuous Glucose Monitor / CGM)

> **Status:** Planned  
> **Target Components:** `core/` (shared DB) + `android_app/` + `web_dashboard/` + `watch-health` skill  
> **Related Roadmap:** [`ble_blood_glucose_monitor.md`](./ble_blood_glucose_monitor.md) · [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`android_mobile_app.md`](./done/android_mobile_app.md) · [`done/gym_workout_tracking.md`](./done/gym_workout_tracking.md) · [`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md)

---

## Problem Statement

`HK13_XXXX` does not have a real blood glucose sensor ([`prd.md`](../prd.md) Section 3.2). To keep all personal health tracking inside this unified local-first platform, we need first-class support for both **finger-prick (pin-prick) blood glucose meter (BGM)** readings and **Continuous Glucose Monitor (CGM)** time-series streams from real medical/external devices.

---

## Goal

Store, ingest, visualize, and correlate **finger-prick blood glucose** and **CGM** data in the shared SQLAlchemy database (`core/`), surfaced in `web_dashboard`, `android_app`, and the `watch-health` skill.

---

## Planned Capabilities

1. **Finger-Prick (Pin-Prick) Blood Glucose Logging:**
   - Log timestamped capillary blood glucose readings from `android_app` or `web_dashboard` (supporting both `mg/dL` and `mmol/L`, normalized to a canonical unit in DB).
   - Attach meal/context tags (`fasting`, `pre_meal`, `post_meal_1h`, `post_meal_2h`, `pre_workout`, `post_workout`, `bedtime`, `other`) and optional notes / meal descriptions.
   - *(Direct BLE import from a Bluetooth Blood Glucose Monitor `0x1808` is tracked in [`ble_blood_glucose_monitor.md`](./ble_blood_glucose_monitor.md).)*
2. **Continuous Glucose Monitor (CGM) Ingestion:**
   - Support importing and syncing continuous interstitial glucose streams (e.g., 1-min or 5-min intervals) with schema-level deduplication (`(source_device, measured_ts_utc)`).
   - Support practical local-first ingestion paths:
     - Local companion bridge / broadcast intake on Android (e.g., Juggluco / xDrip+ local broadcast or local Nightscout-compatible API).
     - File import (standard CGM CSV exports such as Libre / Dexcom) via `web_dashboard` or `watchctl`.
     - Optional direct BLE ingestion where open protocols exist.
3. **Glucose Analytics & Unified Timeline Visualization:**
   - **24h Synchronized Timeline (`web_dashboard/` & `android_app/`):** Overlay CGM curves and finger-prick point readings on the same timeline as Heart Rate, Sleep, Steps, Workouts, Stress, HRV, and `daily_notes` so you can see how meals, sleep, stress, and gym sessions affect glucose.
   - **Standard Glycemic Metrics:** Time in Range (TIR, configurable target band e.g. 70–140 or 70–180 mg/dL), Time Above/Below Range, mean glucose, Glucose Management Indicator (GMI), and glycemic variability (%CV / SD), plus BGM-vs-CGM calibration/comparison points.
4. **Holistic AI / Skill & Home Assistant Integration:**
   - Expose glucose summaries, TIR, and post-meal/post-workout spikes via the backend API for the `watch-health` skill.
   - Optional local low/high glucose alerts via `android_app` or Home Assistant MQTT (non-medical informational alerts).

---

## Open Design Questions

- **Canonical Unit & Schema (`core/`):** Store glucose canonically in `mg/dL` (or `mmol/L`) in a unified `glucose_readings` table with `source_type` (`finger_prick` vs. `cgm`), `context_tag`, `trend_rate`, and `device_id` — or separate tables for point BGM vs. high-frequency CGM streams.
- **CGM Hardware Target:** Which specific CGM sensor / local collector (e.g., FreeStyle Libre via Juggluco/xDrip+, Dexcom, or CSV export) to prioritize first.
- **Medical Disclaimer:** Clearly mark dashboard/skill insights as personal tracking/informational only (not for clinical dosing decisions).
