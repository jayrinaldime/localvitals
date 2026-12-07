# Feature: Gym & Workout Tracking + AI Workout Planning

> **Status:** Completed (Epics 12–15, `AD-020`–`AD-023`)  
> **Design Doc:** [`docs/gym_workout_tracking/design.md`](../../docs/gym_workout_tracking/design.md)  
> **Implementation Epics:** [`android_app/epics/done/README.md`](../../android_app/epics/done/README.md) (Epics 12–15)  
> **Target Components:** `android_app/` + `web_dashboard/` + `core/` (shared DB) + `watch-health` skill  
> **Related Roadmap:** [`android_mobile_app.md`](./android_mobile_app.md) · [`watch_health_skill_remote_api.md`](./watch_health_skill_remote_api.md) · [`body_metrics_and_blood_pressure.md`](../body_metrics_and_blood_pressure.md)

---

## Goal

Turn the Android companion app and `web_dashboard` into a complete **local-first gym & workout tracker** with **workout-type-specific UIs** (cardio vs. strength/weightlifting) that pair real-time `HK13_XXXX` heart rate biometrics with per-set weight-training progression, personal records, calorie logging, server sync, and AI-assisted workout planning.

---

## Workout-Type-Specific UIs (`android_app/`)

Each workout category gets a purpose-built live tracking UI tailored to how that activity is actually performed at the gym, while recording everything offline-first on the phone and syncing to the home server:

### 1. Cardio & Continuous Workouts (e.g., Treadmill, Cycling, Elliptical, Rowing, Walking)
- **Live Heart Rate Dashboard:**
  - Starts an app-controlled workout on `HK13_XXXX` via **`0x77 [action, sportType]`** (`1=Start, 2=Pause, 3=Resume, 4=Stop`) and receives continuous live **`0x78`** pushes (`heart_rate_bpm`, `duration_sec`, `steps`, `distance_m`, and watch-computed `kcal`).
  - Displays large live **BPM**, current **HR Zone** (Zone 1–5 via Tanaka max HR from `users.birth_year`), a live **rolling HR chart**, **elapsed session timer** with Start / Pause / Resume / Finish controls, and optional **target HR zone drift alerts** (gentle phone vibration or watch haptic nudge when HR stays outside the planned zone, e.g., Zone 2, for >30s).
- **Session Recording (Phone + Server):**
  - Records exact **start time**, **end time**, **active duration**, and the timestamped **live HR stream** (stored at 1 sample/5s, plus avg/max/min HR and time-in-zone summary) locally on the phone (`Room`) and syncs it to the home server (`core/` SQLAlchemy DB).
- **Calories Burned & Machine Metrics:**
  - Pre-fills watch-computed `kcal` from `0x78` and lets the user override/edit **calories burned** (e.g., entering the treadmill console reading at finish) so the workout's energy expenditure is stored as part of daily activity totals and shown on the 24h timeline.
  - Optional cardio-specific fields per subtype (e.g., distance, average speed/pace, incline for treadmill; resistance/cadence for cycling).

### 2. Strength & Weightlifting Workouts (e.g., Chest, Back, Legs, Shoulders, Arms, Core)
- **Muscle-Group & Exercise-Specific UI:**
  - Select a muscle group / category (e.g., **Chest**, **Back**, **Legs**, **Shoulders**, **Arms**, **Core**) and pick specific exercises or **individual gym machines** (e.g., Bench Press, Incline Dumbbell Press, Chest Press Machine, Cable Fly), or launch directly from a saved workout plan.
- **Flexible Per-Set Weight & Rep Logging:**
  - Configure the **weight/load** (`kg` or `lb`), **number of sets**, and **repetitions per set** with **independent per-set rows** so real-world drop-offs, warm-ups, and weight changes are captured accurately rather than forcing identical reps across every set:
    - *Example (Chest — Bench Press):*
      - **Set 1:** `60 kg` × `5 reps` ✓
      - **Set 2:** `60 kg` × `4 reps` ✓
      - **Set 3:** `60 kg` × `3 reps` ✓
  - Quick "+ Add Set" pre-fills the previous set's weight/reps (or last session's numbers) for fast one-handed edits between sets, while allowing per-set overrides for weight, reps, set type (`warm-up`, `working`, `drop`, `failure`), and optional RPE/notes.
  - Beginner-friendly **auto-progression hint** (e.g., *"Hit 3×12 last time → try +2.5 kg today"*) when all sets reach the top of the target rep range, plus compact inline **1–2 line form cues** (`form_cues`) alongside seat/pin `machine_notes`.
  - Built-in **rest timer** triggered when checking off a set, optional **YouTube form-demo link** (`▶ Watch Form Demo` opening directly in YouTube via external intent, added manually or populated by the AI planner), plus optional **live HR overlay** (compact BPM pill + background HR recording) and **calories burned** entry on session finish.

### 3. Mixed / Full Gym Sessions
- Support standalone **Cardio** sessions, standalone **Strength** sessions, or **combined gym visits** (e.g., 15-minute treadmill warm-up followed by a Chest weightlifting block) under a unified session timeline with shared start/end timestamps, continuous HR trace, and total calories burned.

### 4. Pre-Planned Workout Schedule & Active Session Checklist
- **Define Workout Days in Advance:** Assign saved workout plans (e.g., **Push Day**, **Pull Day**, **Legs**, **Cardio Day**, or **Rest Day**) to days of the week (Mon–Sun) and optionally override specific calendar dates when rescheduling a gym day.
- **Start Scheduled Workout & View Today's Checklist:**
  - Opening the Workout screen on `android_app/` surfaces today's scheduled workout (e.g., *"Today: Push Day — 5 exercises"* or *"Today: Cardio — Treadmill 30 min"*) along with an optional **recovery-aware readiness banner** when Energy Score, Sleep, or elevated Resting HR (`+2σ`) suggests scaling back to lighter loads or Zone 2 cardio.
  - Tapping **"Start Scheduled Workout"** transitions the session to **active**, displaying the workout type(s) and the full **exercise/activity checklist** for that day with a live progress header (e.g., `2 of 5 completed · 3 remaining`).
- **Select, Execute & Mark Individual Items Finished (Flexible Order):**
  - Tap **any item** from the checklist (not forced into strict order—useful when a gym machine is occupied) to **Start & Execute** it in its workout-type-specific UI (Strength per-set weight/rep logger or Cardio live-HR timer).
  - When done with that exercise/activity, tap **"Finish Item"** to mark it as **Completed** and return to the checklist, where completed items appear checked off with a compact summary (e.g., `3 sets · 60 kg · 5/4/3 reps` or `30 min · 320 kcal`) while **remaining items** stay highlighted at the top.
  - Supports **Skipping** an item or **+ Adding** an unplanned exercise mid-session, and persists checklist progress locally so backgrounding the app never loses state.
- **Schedule Adherence:** Track completed vs. planned days (and per-item completion) on a weekly calendar view in both `android_app/` and `web_dashboard/` so skipped or swapped days are visible when adjusting plans.

---

## Planned Capabilities

1. **Live Workout Biometrics & Activity Persistence (`android_app/` + `core/`):**
   - Stream **live Heart Rate, steps, distance, and kcal** from `HK13_XXXX` using app-controlled workout mode (`0x77` / `0x78`) during active cardio or strength sessions, showing real-time BPM, HR zone, session duration, and post-workout HR recovery.
   - Persist session metadata (`workout_type`, `start_ts_utc`, `end_ts_utc`, `calories_burned`), checklist item states, per-set logs (supporting both rep-based and timed isometric sets), and live workout HR samples offline-first on the phone and sync them bidirectionally to the home server so every workout appears in both `android_app` and `web_dashboard` daily activity views.
2. **Strength & Weight Training Progress Tracking:**
   - Log exercises and **individual gym machines** (with optional seat/pin setup notes) using independent per-set weight & rep rows, rest timers, and RPE/notes.
   - Automatically track and highlight **Personal Bests (PRs)** per individual machine/exercise — including **max weight**, **max reps at a given weight**, **estimated 1RM**, total volume progression (`sum(weight × reps)`), and **weekly working sets per muscle / sub-muscle** (e.g., `biceps`, `triceps`, `quads`, `upper_chest` via optional `target_muscle`) to support hypertrophy/bulking volume targets as well as strength-retention tracking during a cut.
3. **Flexible Plan & Exercise Authoring (`android_app/`, `web_dashboard/` & AI Skill):**
   - **Pre-Built Beginner Machine Catalog (Seed Data):** Ship a curated starter catalog of ~25–30 common commercial gym machines and exercises (e.g., Leg Press, Chest Press, Lat Pulldown, Seated Row, Shoulder Press, Treadmill, Recumbent Bike, Elliptical) pre-populated with `muscle_group`, `equipment_type`, `weight_basis`, and short beginner `form_cues` so new users can start on Day 1 without manual setup.
   - **Create & edit manually on Phone or Web:** Add custom exercises/machines (with optional inline `form_cues` and YouTube demo links), create reusable workout plans with a clear **Goal & Why** (`goal` + `goal_description` + optional per-exercise `purpose`), and assign them to the weekly schedule on either `android_app/` (100% offline) or `web_dashboard/`.
   - **Sync & Visualize:** Sync gym sessions, cardio HR traces, calories burned, per-set exercise logs, plans, schedules, and PRs bidirectionally between Android and `core/`, and view progression charts, schedule adherence, and 24h workout HR overlays in `web_dashboard`.
4. **AI / Skill-Driven Workout Plan Generation (`watch-health` / Fitness Skill):**
   - Expose workout history (cardio + per-set strength logs), per-machine PRs, body measurements, and recovery metrics (Energy Score, HRV, Sleep, Resting HR) via the backend API ([`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md)).
   - Allow an AI skill to analyze progress, rep drop-off patterns, plateaus, and recovery state to **generate or adapt workout plans** tailored to the user's stated goals (e.g., strength, hypertrophy, fat loss, endurance) and optionally save those plans back into the dashboard/app.

---

## Architecture & Database Summary

Full UI flows, BLE `0x77`/`0x78` lifecycle, API contracts, and column-level schemas for both **Server (`core/` SQLAlchemy)** and **Local Phone (`android_app/` Room)** live in [`docs/gym_workout_tracking/design.md`](../../docs/gym_workout_tracking/design.md) (single source of truth).

At a glance, the feature introduces **8 normalized, bidirectionally synced tables** (`client_uuid` + `deleted_utc` tombstones + local `sync_state`):
1. `workout_exercises` — Exercise & gym machine catalog (`muscle_group`, optional `target_muscle`, `equipment_type`, `weight_basis`, `machine_notes`, `form_cues`, `demo_video_url`).
2. `workout_plans` — Reusable manual or AI-generated templates (`workout_type`, `goal`, `goal_description`, `source`).
3. `workout_plan_items` — Ordered exercises & strength/cardio targets (`purpose`, `target_sets`, `target_reps_*`, `target_weight_kg`, `rest_sec`, `target_duration_sec`).
4. `workout_schedule` — Recurring weekly splits (`day_of_week`) and one-off calendar `date_override` swaps (`plan_id = NULL` for Rest Days).
5. `workout_sessions` — Cardio, strength, or mixed sessions (`start_ts_utc`, `end_ts_utc`, `calories_burned`, `calories_source`, HR & cardio rollups).
6. `workout_session_items` — Active gym checklist state per item (`pending` | `in_progress` | `completed` | `skipped`, `planned_order` vs. `execution_order`).
7. `workout_sets` — Independent per-set logs (`weight_kg`, nullable `reps` or `duration_sec`, `set_type`, `rpe`, `rest_sec`) supporting variable drop-offs (e.g., `5 / 4 / 3` reps) and timed holds.
8. `workout_hr_samples` — Live BLE HR stream persisted at 1 sample/5s (`session_id`, `measured_ts_utc`, `bpm`, `hr_zone`).

---

## Open Design Questions

- **Live `HK13_XXXX` Hardware Verification (Phase 0):** Confirm on the physical `HK13_XXXX` band that `0x77 [1, 7]` (Running) and `0x77 [1, 10]` (Workout) trigger continuous `0x78` telemetry pushes and clean pause/resume/stop.
- **Calorie Reconciliation:** Verify the best daily summary presentation when combining watch `activity_15m` buckets with workout `calories_burned` (`watch` / `machine` / `manual` / `estimated`) without double-counting.
- **Plan Handoff Format:** Standard JSON schema for workout plans so `android_app/`, `web_dashboard/`, and `watch-health` AI skills can create/update plans cleanly.
