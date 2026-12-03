# Feature: Bluetooth Smart Body Tape Measure (Circumference) Support

> **Status:** Planned (hardware already owned; BLE service/protocol discovery pending)  
> **Target Components:** `core/` (BLE driver + shared DB) + `sync_server/` + `cli/` (`watchctl`) + `web_dashboard/` + `android_app/` + `watch-health` skill  
> **Related Roadmap:** [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) · [`ble_body_weight_scale.md`](./ble_body_weight_scale.md) · [`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md) · [`measurement_reminders.md`](./measurement_reminders.md)

---

## Problem Statement

Logging body circumferences (waist, chest, shoulders, neck, hips, biceps, forearms, thighs, calves) manually takes multiple steps and is easy to mistype. A dedicated home **Bluetooth smart body tape measure** already exists and can stream live circumference readings directly into the platform—feeding both long-term trend charts and the [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) 3D avatar without a vendor cloud app.

---

## Goal

Add direct, local-first **BLE** support for an external **Bluetooth smart body tape measure** so circumference readings stream live and save cleanly into `body_measurements` (`core/`), updating `web_dashboard`, the 3D body visualization, `android_app`, and `watch-health`.

---

## Planned Capabilities

1. **BLE Protocol Discovery & Pluggable Device Driver (`core/`):**
   - Inspect the owned smart tape's BLE advertisements and GATT notify characteristics (smart body tapes typically use vendor-specific GATT notify frames carrying live length, unit `cm`/`in`, mode `circumference` vs. `linear` to account for tape housing offset, and hold/lock button state).
   - Parse and validate live length updates and locked/confirmed readings with Pydantic v2, normalizing all stored values to canonical `cm` while preserving display unit preferences (`cm` / `in`).
   - Support optional tape battery status (`0x180F` or vendor payload) and unit/mode flags.
2. **Guided Measurement Session Flow (`web_dashboard/` & `android_app/`):**
   - Because a tape measure knows *length* but not *which body part* is being measured, provide a guided **Measurement Session** workflow:
     - Select a target body part (e.g., Waist, Chest, Hips, Neck, Shoulders, Left/Right Biceps, Forearms, Thighs, Calves) or step through a configurable checklist sequence automatically.
     - Display the live streaming circumference from the tape in real time; pressing the **hold/confirm button** on the tape (or tapping **Save** in the UI) commits the reading and advances to the next body part.
   - Support quick single-measurement capture (e.g., waist-only check-in) as well as full-body sessions.
3. **Storage, Deduplication & Direct 3D Visualization Feed (`core/`, `web_dashboard/`):**
   - Save confirmed measurements into `body_measurements` ([`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md)) with `source = "ble_tape_measure"`, `source_device_mac`, timestamp, and user profile ownership ([`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md)).
   - Immediately reflect newly captured circumferences in 30-day / 90-day delta cards and the interactive 3D human body figure ([`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md)).
   - Automatically mark matching body-measurement reminders in [`measurement_reminders.md`](./measurement_reminders.md) as completed.
4. **Home Sync, CLI & AI Skill Integration (`sync_server/`, `cli/`, `watch-health`):**
   - **`android_app/` & `cli/` (`watchctl`):** Primary interactive BLE capture during a measurement session (since the user picks/confirms each body part in real time).
   - **`sync_server/`:** Optional home BLE bridge so `web_dashboard` on a desktop/tablet can run a live guided measurement session over the server's BLE adapter when the tape is in range.
   - Expose circumference trends and waist-to-height / waist-to-hip ratios via `/api/v1/health-report` for `watch-health`.

---

## Open Design Questions

- **Exact Tape Protocol:** Capture BLE advertisements and GATT notifications from the owned smart body tape while pulling, holding, and toggling `cm`/`in` and circumference/linear modes to document its exact frame format (keeping real MAC/device names out of tracked files).
- **Circumference vs. Linear Mode Offset:** Verify whether the tape already adds its physical body-housing offset in circumference mode or if the driver needs to apply a device-specific offset.
- **Session UX & Hardware Confirm Button:** Confirm whether the tape sends a distinct "hold / confirmed" flag over BLE when its physical button is pressed so users can step through a full-body measurement checklist completely hands-free.
