# Feature: Recurring Measurement Reminders

> **Status:** Planned  
> **Target Components:** `core/` (shared DB) + `android_app/` + `web_dashboard/` + optional `sync_server/` (Home Assistant / watch vibration)  
> **Related Roadmap:** [`medication_reminders.md`](./medication_reminders.md) · [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`blood_glucose_and_cgm.md`](./blood_glucose_and_cgm.md) · [`done/diet_and_calorie_tracking.md`](./done/diet_and_calorie_tracking.md) · [`android_mobile_app.md`](./done/android_mobile_app.md) · [`home_assistant_integration.md`](./home_assistant_integration.md)

---

## Goal

Provide configurable, local-first **recurring reminders** to prompt regular logging of manual health measurements (such as **blood pressure**, **weight**, **body measurements**, **finger-prick blood glucose**, and **daily notes/meals**) so longitudinal health data stays consistent without gaps.

---

## Planned Capabilities

1. **Flexible Per-Metric Schedules:**
   - Enable/disable reminders independently for each metric (e.g., Blood Pressure, Weight, Body Measurements, Finger-Prick Blood Glucose, Daily Notes).
   - Support common cadences:
     - **Daily** (single or multiple times per day, e.g., morning & evening BP)
     - **Weekly** (specific weekday(s) & time, e.g., Sunday morning body measurements)
     - **Custom interval** (every *N* days at a preferred time)
2. **Smart Completion Awareness (No Unnecessary Nagging):**
   - Check the shared database before/when firing: if a reading for that metric has already been logged during the current scheduled window, automatically mark the reminder complete and skip notifying.
   - Support **Snooze** (e.g., +15m / +1h) and **Skip** actions.
3. **Multi-Channel Local Delivery:**
   - **Android App Notifications (`android_app/`):** Offline-capable local notifications (`WorkManager` / `AlarmManager`) that deep-link straight to the corresponding quick-log screen (e.g., tap → log BP or weight immediately).
   - **Home Assistant & Watch Haptics (Optional, via `sync_server/`):** Expose due/overdue reminder states to Home Assistant MQTT so home automations can optionally nudge via watch vibration (`0x72`/`0x50`) or speaker TTS when at home.
4. **Synced Reminder Settings (`web_dashboard/` & `android_app/`):**
   - Store reminder rules in the shared SQLAlchemy database (`core/`) so schedules can be configured from either `web_dashboard` or `android_app` and kept in sync.

---

## Open Design Questions

- **Context-Aware Timing:** Optionally tie morning reminders (e.g., fasting weight / BP / glucose) to detected wake-up time rather than a rigid wall-clock time.
- **Schema Design (`core/`):** `measurement_reminders` table (`metric_type`, `enabled`, `frequency`, `days_of_week`, `time_of_day`, `grace_window_min`, `delivery_channels`, `last_triggered_at`).
