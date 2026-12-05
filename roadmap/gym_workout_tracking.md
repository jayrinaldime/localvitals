# Feature: Gym & Workout Tracking + AI Workout Planning

> **Status:** Planned  
> **Target Components:** `android_app/` + `web_dashboard/` + `core/` (shared DB) + `watch-health` skill  
> **Related Roadmap:** [`android_mobile_app.md`](./done/android_mobile_app.md) · [`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md) · [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md)

---

## Goal

Turn the Android companion app and `web_dashboard` into a complete **local-first gym & strength training tracker** that pairs real-time `HK13_XXXX` biometrics with weight-training progression, personal records, and AI-assisted workout planning.

---

## Planned Capabilities

1. **Live Workout Biometrics on Android (`android_app/`):**
   - Stream **live Heart Rate** from `HK13_XXXX` during active gym sessions using the verified BLE live measurement channel (`0x69(type=1)` / `0x6A`), showing real-time BPM, HR zone, session duration, and post-workout HR recovery.
   - Persist live workout HR streams alongside the workout session so each set/session is linked to real physiological effort.
2. **Strength & Weight Training Progress Tracking:**
   - Log exercises and **individual gym machines** with sets, reps, weight/load, RPE/notes, and rest timers.
   - Automatically track and highlight **Personal Bests (PRs)** per individual machine/exercise — including **max weight**, **max reps at a given weight**, **estimated 1RM**, and total volume progression over time.
3. **Sync to Web Dashboard & Workout Plan Builder (`web_dashboard/`):**
   - Sync gym sessions, exercise logs, and PRs from the Android app into the shared SQLAlchemy database (`core/`).
   - View exercise progression charts, volume/PR history, and workout HR overlays in `web_dashboard`.
   - Create, edit, and organize structured **workout plans / templates** (e.g., Push/Pull/Legs, target sets/reps/weights per machine) in `web_dashboard` and sync them down to the Android app for gym-floor use.
4. **AI / Skill-Driven Workout Plan Generation (`watch-health` / Fitness Skill):**
   - Expose workout history, per-machine PRs, body measurements, and recovery metrics (Energy Score, HRV, Sleep, Resting HR) via the backend API ([`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md)).
   - Allow an AI skill to analyze progress, plateaus, and recovery state to **generate or adapt workout plans** tailored to the user's stated goals (e.g., strength, hypertrophy, fat loss, endurance) and optionally save those plans back into the dashboard/app.

---

## Open Design Questions

- **Schema Design (`core/`):** Normalized tables for `exercises` / `machines` (supporting gym-specific machine names & seat/pin notes), `workout_plans`, `workout_sessions`, `workout_sets`, and `workout_hr_samples`.
- **BLE Session Battery Impact:** Managing continuous `0x69(type=1)` streaming duration and clean `0x6A` shutdown if a workout is paused or the phone disconnects.
- **Plan Handoff Format:** Standard JSON schema for workout plans so both `web_dashboard` and AI skills can create/update plans cleanly.
