# Design Document: Gym & Workout Tracking + Scheduled Splits

> **Status:** Planned (Design Complete)  
> **Target Components:** `core/` (shared DB & analytics) · `android_app/` (Kotlin/Compose/Room/BLE) · `web_dashboard/` (FastAPI + React/ECharts) · `skills/watch-health/`  
> **Related Docs:** [`roadmap/gym_workout_tracking.md`](../../roadmap/gym_workout_tracking.md) · [`android_app/docs/ui_design.md`](../../android_app/docs/ui_design.md) · [`android_app/docs/architectural_design.md`](../../android_app/docs/architectural_design.md) · [`decisions.md`](../../decisions.md) (`D-018`, `D-020`)

---

## 1. Overview & Goals

This feature adds a complete, **offline-first gym and workout tracking system** to the local-first companion platform, pairing live `HK13_XXXX` heart rate biometrics with structured strength and cardio logging:

1. **Workout-Type-Specific Mobile UIs:** Dedicated gym-floor interfaces for **Cardio** (e.g., treadmill with live BLE heart rate, HR zones, elapsed timer, and calories burned) and **Strength / Weightlifting** (muscle-group & machine-specific per-set weight and variable rep logging, e.g., Set 1: `5 reps`, Set 2: `4 reps`, Set 3: `3 reps`).
2. **Pre-Planned Weekly Splits & Active Checklist:** Schedule reusable workout plans in advance (e.g., **Push Day**, **Pull Day**, **Cardio Day**, **Rest Day**), launch today's scheduled workout on the phone, select exercises in **any order**, execute them, mark each item finished, and track remaining items live.
3. **Offline-First Phone Storage + Home Server Sync:** Persist every session, checklist item, set, calorie entry, and live HR stream locally in Android `Room` with zero network requirement at the gym, then sync bidirectionally into the shared `core/` SQLAlchemy database for `web_dashboard/` analytics and `watch-health` AI planning.

---

## 2. Mobile UI & User Flows (`android_app/`)

The UI follows the existing Material 3 dark-first visual system in [`android_app/docs/ui_design.md`](../../android_app/docs/ui_design.md):
- **Surfaces:** Canvas `#090C12`, Surface `#111622`, Elevated `#182032` (Light mode parity `#F8FAFC` / `#FFFFFF` / `#F1F5F9`).
- **Metric Accents:** Primary/Strength Sky `#38BDF8`, Live HR Rose `#FB7185`, Completed/Synced Emerald `#34D399`, Calories/Rest/Pending Amber `#FBBF24`, Pull/Secondary Indigo `#818CF8`.
- **Typography:** Tabular numerals (`tnum`) for all timers, BPM readouts, weights, reps, and calorie counters so numbers never jitter.
- **Navigation Placement:** Add **Workout** as a **5th destination** in the floating bottom navigation pill (`Today` · `Workout` · `Logs` · `Watch` · `Settings`) so gym-floor access is always 1 tap away without displacing `Settings`.

### 2.1 Screen Flow

```mermaid
flowchart LR
    H["1. Workout Home\n& Weekly Split Schedule"] -->|"Start Scheduled\n(Strength / Mixed)"| C["2. Active Workout\nChecklist"]
    H -->|"Start Scheduled\n(Cardio-Only)"| R["3B. Cardio / Treadmill\nLive HR UI"]
    C -->|"Tap Strength Item\n(Any Order)"| S["3A. Strength / Lifting\nPer-Set UI"]
    C -->|"Tap Cardio Item\n(Any Order)"| R
    S -->|"Mark Exercise Finished"| C
    R -->|"Finish & Save Item"| C
    C -->|"Finish Workout\n& Log Calories"| H
```

### 2.2 Screen 1 — Workout Home & Weekly Split Schedule
- **Weekly Split Strip (Mon–Sun):** Displays each day's scheduled plan badge (`Push`, `Pull`, `Cardio`, `Rest`).
  - Tapping a weekday previews that day's planned workout card, its **Goal & Why** banner (e.g., `Goal: Strength — Build upper-body pushing strength with progressive overload`), and exercise list.
  - Tapping **Edit Split** lets the user assign/cycle plans per weekday or create a one-off calendar date override (e.g., swapping Tuesday Pull and Wednesday Cardio).
- **Plan & Exercise Authoring (3 Ways — All Synced Bidirectionally):**
  - **Manual on Phone (`android_app/`):** Dedicated **Manage Plans & Exercises** sheet/screen to create or edit exercises (name, muscle group, machine notes, YouTube URL) and build custom workout plans (name, workout type, goal category, plain-English **Goal / Why** description, and ordered exercises with targets) 100% offline.
  - **Manual on Web (`web_dashboard/`):** Full desktop plan & weekly schedule builder synced down to the phone.
  - **AI / LLM-Generated (`watch-health` skill):** The LLM creates tailored plans (with `source="ai_generated"`, clear `goal_description`, per-exercise `purpose`, and YouTube `demo_video_url` links) via the backend API; once synced to the phone, they are **fully editable** by the user just like manual plans.
- **Today's Scheduled Workout Card & Readiness Nudge:** Highlights today's planned workout type, goal badge + why summary, item count, and exercise preview with a primary CTA: **`Start Scheduled <Plan Name>`**. When existing recovery telemetry flags lower readiness (e.g., elevated Resting HR `+2σ` above baseline or short sleep `< 5h`), displays a subtle non-blocking banner suggesting lighter loads or swapping to Zone 2 cardio.
- **Starter Beginner Catalog:** On first launch (or via one-tap import), pre-populates `workout_exercises` with ~25–30 common commercial gym machines and cardio equipment (`muscle_group`, `equipment_type`, `weight_basis`, and beginner `form_cues`) so users do not start from an empty list.
- **Active Session Banner & Quick Starts:** If a session is already in progress, displays a **Resume** banner with completion count (`e.g., 1/4 completed`), plus quick-start cards for ad-hoc **Live Cardio** or **Quick Lift**.

### 2.3 Screen 2 — Active Scheduled Workout Checklist
- **Top Status Bar:** Back navigation to Schedule + live pulsing **`HK13_XXXX` HR pill** (`148 BPM`).
- **Session Progress Card:** Shows session title, start time, live elapsed timer, completion progress bar (`completed / total`), and remaining count.
- **Remaining Items Section:** Lists all `pending` and `in_progress` items with muscle/cardio tag, exercise name, and target sets/reps or duration.
  - **Non-Linear Selection:** Users can tap **Start** / **Continue** on *any* item in *any* order (e.g., skipping an occupied bench and starting Cable Fly first), or tap **Skip** to mark an item skipped.
- **Finished Section:** Collapses completed items below Remaining with emerald checkmarks and compact summaries (e.g., `3 sets · 60 kg · 5/4/3 reps` or `15:00 · 165 kcal`); tapping any finished item reopens it for edits.
- **Session Finish Footer:** Allows adjusting/entering overall **Session Calories Burned** (`kcal`) and tapping **`Finish Workout & Save Session`**, stamping `end_ts_utc` and queuing the session for server sync.

### 2.4 Screen 3A — Strength / Weightlifting Execution UI
- **Header & Context:** Back to Checklist, automatic **Rest Timer pill** (auto-initialized from `workout_plan_items.rest_sec`, e.g., `120s` for compound lifts vs. `60s` for isolation), compact **Live HR pill**, muscle group badge (e.g., `Chest`), exercise/machine name (e.g., `Barbell Bench Press`), machine setup note (`Flat Bench · Grip #3`), compact inline **1–2 line `form_cues`** right above the set rows, inline **"Last time"** reference (e.g., `Last time: 60 kg · 5 / 4 / 3 reps`) with an automatic **double-progression hint pill** (e.g., `Hit 3×12 last time → try +2.5 kg`) when all working sets met `target_reps_max`, live total volume (`sum(weight × reps)`), and—when a `demo_video_url` is set—a compact **`▶ Watch Form Demo`** link pill that opens the validated `https://` YouTube tutorial directly in the YouTube app / browser (via Android `ACTION_VIEW`) without interrupting the active workout timer or live BLE workout service.
- **Exercise Tutorial Link Editing:** Both the mobile exercise editor and `web_dashboard/` allow adding/editing an optional **YouTube URL** (`demo_video_url`, validated `https://` scheme) and **`weight_basis`** (`total` | `per_hand` | `bodyweight`, so dumbbell exercises clearly indicate per-hand vs. total weight); the `watch-health` AI skill can also populate these automatically when generating beginner-friendly workout plans.
- **Independent Per-Set Rows:** Each set row stores and edits its own values independently rather than forcing uniform reps across all sets:
  - Set number (`#1`, `#2`, `#3`…) + tappable set type (`working` | `warmup` | `drop` | `failure`).
  - Independent **Weight** stepper/input (`kg` or `lb`, canonical `weight_kg` stored in DB; shows per-hand label when `weight_basis = 'per_hand'`).
  - Independent **Reps** (or **Duration (sec)** for timed isometric exercises like Planks / Dead Hangs) stepper/input — naturally supporting drop-offs such as **Set 1: 5 reps**, **Set 2: 4 reps**, **Set 3: 3 reps**.
  - Per-set **Done (`✓`)** toggle that stamps `completed_ts_utc` and triggers the rest timer.
- **`+ Add Set` Button:** Appends a new set pre-filled from the previous set for fast one-handed edits.
- **`Mark Exercise Finished ✓` CTA:** Marks the `workout_session_items` row `completed` (`completed_ts_utc`) and returns immediately to the Active Checklist with the updated remaining count.

### 2.5 Screen 3B — Cardio / Treadmill Live Heart Rate UI
- **Live BLE Workout Hero Card:**
  - Starts an app-controlled workout on `HK13_XXXX` via **`0x77 [1, sportType]`** (Pause `2`, Resume `3`, Stop `4`) and receives continuous live **`0x78`** telemetry pushes (`heart_rate_bpm`, `duration_sec`, `steps`, `distance_m`, and watch-computed `calories_kcal`).
  - Displays large tabular **BPM**, live **HR Zone badge** (`Zone 1`–`Zone 5`, computed from max HR via Tanaka `208 − 0.7 × age` using `users.birth_year`, fallback `190 bpm`), **elapsed timer**, and a **rolling live HR sparkline**, plus an optional **Target HR Zone Drift Alert** (gentle phone vibration / watch haptic nudge if HR stays outside `target_hr_zone` for `> 30s`).
  - Live summary tiles: **Avg HR**, **Max HR**, and **Recorded Samples** count.
- **Calories Burned & Machine Metrics Card:**
  - Pre-populates watch-computed calories from `0x78` (`calories_source="watch"`), with an editable **Calories Burned (`kcal`)** override and source toggle (`Treadmill / Machine` | `Watch` | `Manual` | `Estimated`) so treadmill console readings can replace or refine the watch estimate.
  - Optional cardio inputs: **Distance**, **Avg Speed / Pace**, and **Incline %**.
- **Session Controls:** **`Pause / Resume Timer`** (sends `0x77 [2/3, sportType]`) and **`Finish & Save ✓`** (sends `0x77 [4, sportType]`), persisting exact `start_ts_utc`, `end_ts_utc`, downsampled `workout_hr_samples`, and `calories_burned` locally and queuing them for server sync.

---

## 3. Database Architecture (`core/` Server & `android_app/` Local Room)

The schema follows the multi-user `v2` architecture (`D-018`) and mobile bidirectional sync model (`D-020`):
- **Server (`core/src/core/db/models.py`, SQLAlchemy 2.x, SQLite/PostgreSQL portable):** Uses auto-increment integer surrogate PKs (`*_id`) scoped by `user_id` (`ON DELETE CASCADE`), partial unique indexes on `(user_id, client_uuid)` where `client_uuid IS NOT NULL`, `created_utc`, `updated_utc`, and `deleted_utc` tombstones.
- **Local Phone (`android_app/`, Room SQLite):** Mirrors all domain columns, uses `(user_id, client_uuid)` as the PK (and `*_client_uuid` for parent links) so workouts work 100% offline with zero server ID round-trips, and adds an indexed local-only `sync_state` (`PENDING_PUSH` | `SYNCED`).
- **Units:** Canonical metric (`weight_kg`, `distance_m`, `avg_speed_kmh`); display converts dynamically based on `users.unit_system` (`metric` | `imperial`).

### 3.1 Entity Relationship Diagram

```mermaid
erDiagram
    users ||--o{ workout_exercises : owns
    users ||--o{ workout_plans : owns
    users ||--o{ workout_schedule : schedules
    users ||--o{ workout_sessions : logs
    workout_plans ||--o{ workout_plan_items : contains
    workout_exercises ||--o{ workout_plan_items : referenced_by
    workout_plans ||--o{ workout_schedule : assigned_to_day
    workout_plans ||--o{ workout_sessions : optional_template
    workout_sessions ||--o{ workout_session_items : tracks_checklist
    workout_exercises ||--o{ workout_session_items : item_exercise
    workout_session_items ||--o{ workout_sets : has_sets
    workout_sessions ||--o{ workout_hr_samples : streams_hr
```

### 3.2 Table Specifications (8 Tables)

#### 1. `workout_exercises` (Exercise & Gym Machine Catalog)
| Column | Server (`core/`) | Local (`Room`) | Notes |
| --- | --- | --- | --- |
| `exercise_id` | `INTEGER PK AUTOINCREMENT` | *(uses `client_uuid`)* | Server PK |
| `user_id` | `INTEGER FK → users.user_id` | `INTEGER PK` (1) | Owner profile |
| `client_uuid` | `VARCHAR(36)` (`UQ` per user) | `TEXT PK` (2) | UUIDv4 |
| `name` | `VARCHAR(128) NOT NULL` | `TEXT NOT NULL` | Exercise or specific gym machine name |
| `muscle_group` | `VARCHAR(32) NOT NULL` | `TEXT NOT NULL` | `chest`, `back`, `legs`, `shoulders`, `arms`, `core`, `full_body`, `cardio` |
| `target_muscle` | `VARCHAR(32) NULL` | `TEXT NULL` | Optional specific sub-muscle (e.g., `biceps`, `triceps`, `quads`, `hamstrings`, `upper_chest`) for targeted hypertrophy volume tracking |
| `equipment_type` | `VARCHAR(32) NOT NULL` | `TEXT NOT NULL` | `barbell`, `dumbbell`, `machine`, `cable`, `bodyweight`, `cardio_machine` |
| `weight_basis` | `VARCHAR(16) NOT NULL DEFAULT 'total'` | `TEXT DEFAULT 'total'` | `total` (barbell/machine) \| `per_hand` (dumbbells) \| `bodyweight` |
| `machine_notes` | `TEXT DEFAULT ''` | `TEXT DEFAULT ''` | Seat/pin/grip setup notes |
| `form_cues` | `TEXT DEFAULT ''` | `TEXT DEFAULT ''` | Short 1–2 line inline beginner form cues displayed above set rows |
| `demo_video_url` | `VARCHAR(512) NULL` | `TEXT NULL` | Optional validated `https://` YouTube demonstration URL, editable manually or populated by AI planner |
| `is_archived` | `INTEGER DEFAULT 0` | `INTEGER DEFAULT 0` | Soft-hide from picker |
| `created_utc` / `updated_utc` / `deleted_utc` | `INTEGER` / `INTEGER` / `INTEGER NULL` | Same | Sync metadata |
| `sync_state` | *(omitted)* | `TEXT DEFAULT 'PENDING_PUSH'` | Local sync queue state |

#### 2. `workout_plans` (Reusable & AI-Generated Workout Templates)
- `plan_id` (server PK) / `(user_id, client_uuid)` (local PK), `name` (e.g. `"Push Day"`, `"Pull Day"`, `"Cardio Day"`), `workout_type` (`cardio` | `strength` | `mixed`), `goal` (`strength` | `hypertrophy` | `fat_loss` | `endurance` | `general_fitness`), `goal_description` (`TEXT DEFAULT ''` — plain-English explanation of *why* this plan is structured this way, shown on the plan card & checklist), `source` (`manual` | `ai_generated`), `is_active`, `notes`, sync metadata.

#### 3. `workout_plan_items` (Ordered Exercises Inside a Plan)
- `item_id` (server PK) / `(user_id, client_uuid)` (local PK), `plan_id` (`ON DELETE CASCADE`) / `plan_client_uuid`, `exercise_id` (`ON DELETE RESTRICT`) / `exercise_client_uuid`, `exercise_order`, `purpose` (`TEXT DEFAULT ''` — optional short "why this exercise" note, e.g. `"Primary compound lift for chest strength"`), strength targets (`target_sets`, `target_reps_min`, `target_reps_max`, `target_weight_kg`, `rest_sec`), optional cardio/timed targets (`target_duration_sec`, `target_distance_m`, `target_hr_zone`), `notes`, sync metadata.

#### 4. `workout_schedule` (Weekly Split & Date Overrides)
| Column | Server (`core/`) | Local (`Room`) | Notes |
| --- | --- | --- | --- |
| `schedule_id` | `INTEGER PK AUTOINCREMENT` | *(uses `client_uuid`)* | Server PK |
| `user_id` / `client_uuid` | `INTEGER FK` / `VARCHAR(36) UQ` | Composite `PK` | Profile & offline key |
| `schedule_type` | `VARCHAR(16) NOT NULL` | `TEXT NOT NULL` | `weekly` \| `date_override` |
| `day_of_week` | `INTEGER NULL` (`0..6`) | `INTEGER NULL` | `0`=Mon … `6`=Sun (for `weekly`) |
| `local_date` | `VARCHAR(10) NULL` | `TEXT NULL` | `YYYY-MM-DD` (for `date_override`) |
| `plan_id` / `plan_client_uuid` | `INTEGER FK → workout_plans` (`ON DELETE SET NULL`) | `TEXT NULL` | `NULL` = explicit Rest Day |
| `slot_order` | `INTEGER NOT NULL DEFAULT 1` | `INTEGER NOT NULL DEFAULT 1` | Allows multiple blocks per day |
| `is_active` | `INTEGER NOT NULL DEFAULT 1` | `INTEGER NOT NULL DEFAULT 1` | Enable/pause slot |
| `notes` | `TEXT DEFAULT ''` | `TEXT DEFAULT ''` | Optional schedule note |
| `created_utc` / `updated_utc` / `deleted_utc` / `sync_state` | Standard sync fields | + `sync_state` | Sync metadata |

#### 5. `workout_sessions` (Workout Activity Header)
| Column | Server (`core/`) | Local (`Room`) | Notes |
| --- | --- | --- | --- |
| `session_id` | `INTEGER PK AUTOINCREMENT` | *(uses `client_uuid`)* | Server PK |
| `user_id` / `client_uuid` | `INTEGER FK` / `VARCHAR(36) UQ` | Composite `PK` | Profile & offline key |
| `plan_id` / `plan_client_uuid` | `INTEGER FK → workout_plans` (`ON DELETE SET NULL`) | `TEXT NULL` | Optional source plan (deleting a plan preserves session history) |
| `source_device_mac` | `VARCHAR(32) FK → devices` (`ON DELETE RESTRICT`, nullable) | `TEXT NULL` | Watch MAC (`AA:BB:CC:DD:EE:FF`) |
| `local_date` / `tz_offset_min` | `VARCHAR(10)` / `INTEGER` | `TEXT` / `INTEGER` | Local calendar alignment |
| `workout_type` / `workout_subtype` | `VARCHAR(16)` / `VARCHAR(32) NULL` | `TEXT` / `TEXT NULL` | `cardio`/`strength`/`mixed`; `treadmill`, `weightlifting`, etc. |
| `title` | `VARCHAR(128) DEFAULT ''` | `TEXT DEFAULT ''` | e.g. `"Push Day"`, `"Morning Treadmill"` |
| `start_ts_utc` / `end_ts_utc` | `INTEGER NOT NULL` / `INTEGER NULL` | Same | Exact start/end (`NULL` while active) |
| `active_duration_sec` | `INTEGER NOT NULL DEFAULT 0` | `INTEGER NOT NULL DEFAULT 0` | Excludes paused time |
| `calories_burned` / `calories_source` | `INTEGER NULL` / `VARCHAR(16) NULL` | Same | `kcal`; `watch` \| `machine` \| `manual` \| `estimated` |
| `distance_m` / `avg_speed_kmh` / `avg_incline_pct` | `REAL NULL` | `REAL NULL` | Optional cardio summary metrics |
| `avg_hr_bpm` / `max_hr_bpm` / `min_hr_bpm` | `INTEGER NULL` | `INTEGER NULL` | Rollup from `workout_hr_samples` |
| `notes` | `TEXT DEFAULT ''` | `TEXT DEFAULT ''` | Session notes |
| `created_utc` / `updated_utc` / `deleted_utc` / `sync_state` | Standard sync fields | + `sync_state` | Sync metadata |

#### 6. `workout_session_items` (Active Session Checklist & Per-Item State)
| Column | Server (`core/`) | Local (`Room`) | Notes |
| --- | --- | --- | --- |
| `session_item_id` | `INTEGER PK AUTOINCREMENT` | *(uses `client_uuid`)* | Server PK |
| `user_id` / `client_uuid` | `INTEGER FK` / `VARCHAR(36) UQ` | Composite `PK` | Profile & offline key |
| `session_id` / `session_client_uuid` | `INTEGER FK → workout_sessions` (`CASCADE`) | `TEXT NOT NULL` | Parent session |
| `exercise_id` / `exercise_client_uuid` | `INTEGER FK → workout_exercises` (`RESTRICT`) | `TEXT NOT NULL` | Exercise / cardio machine |
| `plan_item_id` / `plan_item_client_uuid` | `INTEGER FK → workout_plan_items` (`ON DELETE SET NULL`) | `TEXT NULL` | `NULL` if added ad-hoc or source plan deleted |
| `item_type` | `VARCHAR(16) NOT NULL` | `TEXT NOT NULL` | `strength` \| `cardio` |
| `status` | `VARCHAR(16) NOT NULL DEFAULT 'pending'` | `TEXT DEFAULT 'pending'` | `pending` \| `in_progress` \| `completed` \| `skipped` |
| `planned_order` / `execution_order` | `INTEGER NOT NULL` / `INTEGER NULL` | Same | Original vs. actual gym order |
| `started_ts_utc` / `completed_ts_utc` | `INTEGER NULL` | `INTEGER NULL` | Per-item execution window |
| `duration_sec` / `distance_m` / `calories_burned` | `INTEGER / REAL / INTEGER NULL` | Same | Optional per-item cardio metrics |
| `notes` | `TEXT DEFAULT ''` | `TEXT DEFAULT ''` | Optional item note |
| `created_utc` / `updated_utc` / `deleted_utc` / `sync_state` | Standard sync fields | + `sync_state` | Sync metadata |

#### 7. `workout_sets` (Per-Set Weightlifting & Timed Logs)
| Column | Server (`core/`) | Local (`Room`) | Notes |
| --- | --- | --- | --- |
| `set_id` | `INTEGER PK AUTOINCREMENT` | *(uses `client_uuid`)* | Server PK |
| `user_id` / `client_uuid` | `INTEGER FK` / `VARCHAR(36) UQ` | Composite `PK` | Profile & offline key |
| `session_id` / `session_client_uuid` | `INTEGER FK → workout_sessions` (`CASCADE`) | `TEXT NOT NULL` | Parent session |
| `session_item_id` / `session_item_client_uuid` | `INTEGER FK → workout_session_items` (`CASCADE`) | `TEXT NOT NULL` | Parent checklist item |
| `exercise_id` / `exercise_client_uuid` | `INTEGER FK → workout_exercises` (`RESTRICT`) | `TEXT NOT NULL` | Exercise performed |
| `set_number` | `INTEGER NOT NULL` | `INTEGER NOT NULL` | `1, 2, 3…` |
| `set_type` | `VARCHAR(16) DEFAULT 'working'` | `TEXT DEFAULT 'working'` | `warmup` \| `working` \| `drop` \| `failure` |
| `weight_kg` | `REAL NOT NULL DEFAULT 0` | `REAL NOT NULL DEFAULT 0` | Canonical load (`0` = bodyweight) |
| `reps` | `INTEGER NULL` | `INTEGER NULL` | Reps completed (`CHECK reps IS NOT NULL OR duration_sec IS NOT NULL`) |
| `duration_sec` | `INTEGER NULL` | `INTEGER NULL` | Hold duration for timed/isometric sets (e.g., Planks, Dead Hangs) |
| `rpe` / `rest_sec` | `REAL NULL` / `INTEGER NULL` | Same | Optional exertion & rest |
| `completed_ts_utc` | `INTEGER NULL` | `INTEGER NULL` | Timestamp set was checked off |
| `notes` | `TEXT DEFAULT ''` | `TEXT DEFAULT ''` | Optional per-set note |
| `created_utc` / `updated_utc` / `deleted_utc` / `sync_state` | Standard sync fields | + `sync_state` | Sync metadata |

#### 8. `workout_hr_samples` (Live BLE Heart Rate Stream — 5s Cadence)
| Column | Server (`core/`) | Local (`Room`) | Notes |
| --- | --- | --- | --- |
| `user_id` | *(derived via `session_id`)* | `INTEGER PK` (1) | Multi-user isolation & offline retention pruning in Room |
| `session_id` / `session_client_uuid` | `INTEGER PK FK → workout_sessions` (`CASCADE`) | `TEXT PK` (2) | Parent session |
| `measured_ts_utc` | `INTEGER PK` | `INTEGER PK` (3) | Exact sample timestamp (Unix sec; stored at **≤ 1 sample / 5s**) |
| `bpm` | `INTEGER NOT NULL` (`CHECK 30..240`) | `INTEGER NOT NULL` | Live heart rate in BPM |
| `hr_zone` | `INTEGER NULL` (`CHECK 1..5`) | `INTEGER NULL` | Computed zone (`1`–`5`) at recording time |
| `sync_state` | *(omitted)* | `TEXT DEFAULT 'PENDING_PUSH'` | Batched push per session |

---

## 4. BLE Live Workout Protocol (`HK13_XXXX` — `0x77` & `0x78`)

Decompiled APK analysis (`HeartActivity.java`, `SportRunningActivity.java`, `Ea/i.java`, `A0/U.java`) confirmed that `0x69(type=1)` is only a **30-second spot-check**, whereas continuous workouts use **`0x77`** (control) + **`0x78`** (live telemetry push) on GATT service `6e40fff0` ([`docs/bluetooth_spec.md`](../bluetooth_spec.md)):

- **Workout Control (`0x77` / `119`):** Payload `[action, sportType]` where `action` = `1` (Start), `2` (Pause), `3` (Resume), `4` (Stop); `sportType` = `7` (Running/Treadmill), `10` (Strength/Workout), `24` (Indoor Cycling), `26` (Elliptical), `27` (Rowing).
- **Live Telemetry Push (`0x78` / `120`):** Watch streams 14-byte packets (`b[0..13]`, multi-byte fields **big-endian**):
  - `b[0]` `sportType` (`u8`), `b[1]` `status` (`1`=Running, `2`=Paused, `3`=Ended/Rejected, `4`=Stop Req, `5`=Resumed)
  - `b[2..3]` `duration_sec` (`u16 BE`), `b[4]` `heart_rate_bpm` (`u8`)
  - `b[5..7]` `steps` (`u24 BE`), `b[8..10]` `distance_m` (`u24 BE`), `b[11..13]` `calories_cal` (`u24 BE`, `÷ 1000` = `kcal`)
- **Storage Cadence & HR Zones:**
  - Persist `workout_hr_samples` at **1 sample per 5 seconds** (~720 rows/hr instead of 3,600) while rendering live 1 Hz updates in the UI.
  - Compute `hr_zone` (`1`–`5`) from `max_hr = 208 − 0.7 × age` (Tanaka formula using `users.birth_year`, fallback `190 bpm`): Zone 1 `<60%`, Zone 2 `60–70%`, Zone 3 `70–80%`, Zone 4 `80–90%`, Zone 5 `>=90%`.
- **Foreground Service & Lifecycle on Android:**
  - Run a lightweight Foreground Service (`foregroundServiceType="connectedDevice"`) with an ongoing notification (`"Workout Active · 148 BPM · 20:45"`) so screen-off never kills `0x78` notifications.
  - If BLE disconnects mid-workout, keep the timer running, show `Reconnecting…`, and auto-reconnect with exponential backoff.
  - Always send `0x77 [4, sportType]` on Finish (or `0x77 [2, sportType]` on Pause) to stop watch PPG streaming cleanly.
  - Respect `BleHandoffController`: active user-initiated workouts on Android temporarily take BLE priority even on Home Wi-Fi, releasing ownership cleanly once `0x77 [4, sportType]` completes.

---

## 5. Bidirectional Sync & Backend API (`core/` & `web_dashboard/`)

### 5.1 Mobile Sync Extension (`/api/v1/sync/mobile/push` & `/pull`)
Extend the existing `D-020` mobile sync payload with workout domains, processed in strict dependency order on push so `*_client_uuid` references resolve cleanly to server integer FKs:
1. `workout_exercises`
2. `workout_plans`
3. `workout_plan_items`
4. `workout_schedule`
5. `workout_sessions`
6. `workout_session_items`
7. `workout_sets`
8. `workout_hr_samples` (batched arrays grouped by `session_client_uuid`, idempotent `ON CONFLICT DO NOTHING` on `(session_id, measured_ts_utc)`)

Conflict resolution follows `D-020`: Last-Write-Wins by `updated_utc` with `deleted_utc` tombstones; `get_sync_version_token()` is updated to include workout table counts and `MAX(updated_utc)` so `web_dashboard/` auto-refresh (`D-016`) picks up synced gym sessions automatically.

### 5.2 Web Dashboard & Skill API Endpoints (`/api/v1/workouts/*`)
- `GET /api/v1/workouts/sessions?start=&end=` — List sessions with HR & calorie summaries (also feeds 24h timeline overlays).
- `GET /api/v1/workouts/sessions/{session_id}` — Full session detail (`items`, `sets`, `hr_samples`).
- `GET /api/v1/workouts/exercises/{exercise_id}/history` — Per-exercise progression, PRs (`max_weight`, `max_reps_at_weight`, estimated Epley `1RM = weight × (1 + reps / 30)`), and volume trends.
- `GET /api/v1/workouts/volume/weekly?weeks=8` — Weekly completed working sets and total tonnage (`sum(weight × reps)`) rolled up by `muscle_group` and optional `target_muscle` (e.g., tracking weekly `biceps` sets during hypertrophy/bulking or verifying strength retention during a cut).
- `GET/POST/PUT/DELETE /api/v1/workouts/plans` & `/api/v1/workouts/schedule` — Manage reusable templates and weekly/date-override schedules from desktop `web_dashboard/` or AI `watch-health` skill.

---

## 6. Calorie Reconciliation & Analytics

- **Calorie Provenance:** Each workout stores `calories_burned` + `calories_source` (`watch` | `machine` | `manual` | `estimated`).
- **Avoiding Double-Counting with Watch `activity_15m`:** Watch 15-minute buckets (`0x43`) continue to store raw watch telemetry untouched. On daily summaries, `core/queries/` computes overlapping `activity_15m` calories during `[start_ts_utc, end_ts_utc]` and uses `max(watch_overlap_kcal, session.calories_burned)` (or surfaces workout calories alongside watch baseline with clear source attribution) so treadmill console calories enrich daily totals without double-counting.
- **AI / `watch-health` Integration:** Include recent workout summaries, schedule adherence, weekly working sets per muscle/sub-muscle, per-machine PRs (for strength retention during cuts or overload during bulks), and rep drop-off trends in `build_health_report()` so the AI advisor can correlate training load with nutrition, body measurements, HRV, Sleep, and Energy Score, propose updated plans, and attach beginner-friendly YouTube `demo_video_url` links per exercise.

---

## 7. Phased Implementation Plan

0. **Phase 0 — Live Hardware Verification (`HK13_XXXX`):**
   - Quick CLI/script verification sending `0x77 [1, 7]` (Running) and `0x77 [1, 10]` (Workout) to confirm continuous `0x78` live HR/steps/distance/calorie pushes and clean `0x77 [2/3/4, sportType]` pause/resume/stop on `HK13_XXXX`.
1. **Phase 1 — Shared Schema & Sync (`core/` + `web_dashboard/` backend):**
   - Add the **8** SQLAlchemy ORM models to `core/src/core/db/models.py`, register in `EXPORTABLE_TABLES`, and extend `ensure_schema_v2` + `get_sync_version_token`.
   - Extend `/api/v1/sync/mobile/{push,pull}` with ordered UUID→FK upsert/pull and add `/api/v1/workouts/*` read/write endpoints with pytest coverage.
2. **Phase 2 — Android Mobile App (`android_app/`):**
   - Add the 8 Room entities, DAOs, starter ~25–30 beginner machine seed catalog, and sync repository integration, plus the 5th **Workout** bottom-nav tab.
   - Implement **Schedule & Today** screen (with Plan Goal/Why banner & recovery-aware readiness nudge), **Active Workout Checklist** (non-linear execution + remaining counter + per-item `purpose`), **Strength Per-Set UI** (with inline `form_cues`, `Last time` + double-progression hint, `weight_basis`, per-exercise rest presets, and `▶ Watch Form Demo`), and **Cardio Live HR BLE UI** (`0x77`/`0x78` + Foreground Service + target HR zone drift alerts).
3. **Phase 3 — Web Dashboard (`web_dashboard/` frontend):**
   - Add `/workouts` page with session history, per-exercise PR & volume charts, 24h timeline HR/workout overlays, and visual **Plan & Weekly Schedule Builder**.
4. **Phase 4 — AI Health Advisor (`skills/watch-health/`):**
   - Expose workout history, PRs, and schedule adherence in `build_health_report()` and add CLI/API helpers for saving AI-generated workout plans (including `goal_description`, per-exercise `purpose`, and YouTube `demo_video_url`).
