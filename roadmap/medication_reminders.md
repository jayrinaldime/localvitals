# Feature: Medication & Supplement Reminders & Scheduling

> **Status:** Planned  
> **Target Components:** `core/` (shared DB) + `web_dashboard/` + `android_app/` + optional `sync_server/` (Home Assistant / watch vibration) + `watch-health` skill  
> **Related Roadmap:** [`measurement_reminders.md`](./measurement_reminders.md) · [`done/diet_and_calorie_tracking.md`](./done/diet_and_calorie_tracking.md) · [`done/android_mobile_app.md`](./done/android_mobile_app.md) · [`home_assistant_integration.md`](./home_assistant_integration.md) · [`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md)

---

## Goal

Provide a local-first **medication and supplement scheduling & reminder system** so you can define when to take each medicine, always see when the **next dose is due**, receive timely reminders, and log actual intake history—keeping all medication and adherence data private in the shared database alongside your wearable biometrics.

---

## Planned Capabilities

1. **Medication & Supplement Catalog (`core/`):**
   - Manage medications and supplements with name, dosage/strength & unit (e.g., `500 mg`, `1 tablet`), intake instructions (e.g., *with food*, *empty stomach*, *before bed*), optional start/end dates (for short-term courses vs. ongoing prescriptions), and active/paused state.
2. **Flexible Dosing Schedules & Next-Dose Tracking:**
   - Support common real-world dosing patterns:
     - **Time of day & frequency per day (MVP core):** Specify a preferred time of day and number of times per day (e.g., *1×/day at 08:00*, *2×/day at 08:00 & 20:00*, or *3×/day starting at 08:00* with auto-spaced or custom times)
     - **Interval-based / rolling schedules** (e.g., every *N* hours such as 6h/8h/12h—optionally recalculating the next due time dynamically from the *actual* last intake timestamp rather than a rigid clock)
     - **Specific weekdays / cyclic schedules** (e.g., Mon/Wed/Fri, weekly, or every *N* days)
     - **Routine- or meal-anchored schedules** (e.g., after breakfast/dinner, before sleep)
     - **As-needed (PRN) with cooldown** (logs intake and displays when the next safe dose is allowed, e.g., minimum +4h/6h interval)
   - Surface a clear **"Next Dose Due"** countdown and daily schedule timeline so you always know what medicine to take next and when.
3. **Intake Logging, Snooze/Skip & Adherence History:**
   - Fast **Take Now**, **Log Custom Time**, **Snooze** (e.g., +15m / +30m / +1h), and **Skip** (with optional reason) actions.
   - Automatically clear/suppress active reminders once the scheduled dose is logged.
   - Track adherence history (on-time, late, missed, skipped) and optionally overlay intake markers on the `web_dashboard/` 24h biometric timeline (e.g., to correlate medication timing with HR, sleep, stress, HRV, BP, or glucose).
4. **Multi-Channel Local Delivery:**
   - **Android App Notifications (`android_app/`):** Offline-capable local alarms (`AlarmManager` / `WorkManager`) with quick notification actions (*Mark Taken*, *Snooze*) directly from the notification shade.
   - **Web Dashboard (`web_dashboard/`):** Dedicated Medications view to manage schedules, check today's upcoming/completed doses, inspect adherence history, and optionally trigger local browser notifications.
   - **Home Assistant & Watch Haptics (Optional, via `sync_server/`):** Expose next-dose timestamps and due/overdue medication states over MQTT Discovery so Home Assistant automations can nudge via watch vibration (`0x72`/`0x50`) or speaker TTS when at home.
5. **Skill & AI Query Support (`watch-health`):**
   - Support natural queries like *"when is my next medicine due?"* or *"did I take my evening meds?"*, and factor medication timing into grounded health/sleep insights.
6. **Optional Supply & Refill Alerts (Nice-to-Have):**
   - Track remaining pill/dose count that decrements automatically on intake and alerts when supply drops below a configurable threshold.

---

## Open Design Questions

- **Rolling vs. Fixed Next-Dose Recalculation:** For interval schedules (e.g., every 8 hours), should taking a dose late automatically shift the next scheduled dose forward by default, or be a per-medication toggle?
- **Shared Reminder Engine:** Should medication reminders share the delivery/notification scheduling infrastructure with [`measurement_reminders.md`](./measurement_reminders.md) while keeping dedicated medication catalog and intake tables?
- **Schema Design (`core/`):**
  - `medications` (`id`, `name`, `dosage`, `unit`, `instructions`, `start_date`, `end_date`, `active`, `stock_remaining`, `refill_threshold`)
  - `medication_schedules` (`id`, `medication_id`, `schedule_type`, `times_per_day`, `times_of_day_json`, `interval_hours`, `days_of_week`, `anchor_type`, `rolling_from_last_intake`, `min_cooldown_hours`, `grace_window_min`, `delivery_channels`, `enabled`)
  - `medication_logs` (`id`, `medication_id`, `schedule_id`, `scheduled_ts_utc`, `taken_ts_utc`, `status`, `dosage_taken`, `notes`)
