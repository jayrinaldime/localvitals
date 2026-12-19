# Story 12.2: Core 8-Table Workout ORM, PR/Volume Analytics, Calorie Reconciliation & Beginner Seed Catalog (`core/`)

**Epic:** [Epic 12 — Workout Core Schema, `0x77`/`0x78` BLE Protocol & Offline Data Layer](./README.md)  
**Status:** `Completed`

## Scope
Add the 8 additive, user-owned SQLAlchemy 2.x workout ORM tables in `core/src/core/db/models.py`, ship the ~25–30 beginner commercial gym machine seed catalog, and implement workout queries/analytics in `core/src/core/queries/workouts.py`.

## Tasks
- [ ] Add all 8 ORM models in `core/src/core/db/models.py` (portable SQLite/PostgreSQL, scoped by `user_id` with `ON DELETE CASCADE`, partial unique `(user_id, client_uuid)`, `created_utc`, `updated_utc`, `deleted_utc`):
  - `WorkoutExercise` (`workout_exercises`): `name`, `muscle_group`, optional `target_muscle`, `equipment_type`, `weight_basis` (`total` | `per_hand` | `bodyweight`), `machine_notes`, `form_cues`, validated `https://` `demo_video_url`, `is_archived`.
  - `WorkoutPlan` (`workout_plans`): `name`, `workout_type` (`cardio` | `strength` | `mixed`), `goal` (`strength` | `hypertrophy` | `fat_loss` | `endurance` | `general_fitness`), `goal_description`, `source` (`manual` | `ai_generated`), `is_active`, `notes`.
  - `WorkoutPlanItem` (`workout_plan_items`): `plan_id` (`CASCADE`), `exercise_id` (`RESTRICT`), `exercise_order`, `purpose`, strength targets (`target_sets`, `target_reps_min`, `target_reps_max`, `target_weight_kg`, `rest_sec`), cardio/timed targets (`target_duration_sec`, `target_distance_m`, `target_hr_zone`).
  - `WorkoutSchedule` (`workout_schedule`): `schedule_type` (`weekly` | `date_override`), `day_of_week` (`0..6`), `local_date`, `plan_id` (`ON DELETE SET NULL`, nullable = Rest Day), `slot_order`, `is_active`, `notes`.
  - `WorkoutSession` (`workout_sessions`): `plan_id` (`ON DELETE SET NULL`), `source_device_mac` (`RESTRICT`, nullable), `local_date`, `tz_offset_min`, `workout_type`, `workout_subtype`, `title`, `start_ts_utc`, `end_ts_utc`, `active_duration_sec`, `calories_burned`, `calories_source` (`watch` | `machine` | `manual` | `estimated`), `distance_m`, `avg_speed_kmh`, `avg_incline_pct`, `avg_hr_bpm`/`max_hr_bpm`/`min_hr_bpm`, `notes`.
  - `WorkoutSessionItem` (`workout_session_items`): `session_id` (`CASCADE`), `exercise_id` (`RESTRICT`), `plan_item_id` (`ON DELETE SET NULL`), `item_type`, `status` (`pending` | `in_progress` | `completed` | `skipped`), `planned_order`, `execution_order`, `started_ts_utc`, `completed_ts_utc`, optional per-item cardio metrics.
  - `WorkoutSet` (`workout_sets`): `session_id` (`CASCADE`), `session_item_id` (`CASCADE`), `exercise_id` (`RESTRICT`), `set_number`, `set_type` (`warmup` | `working` | `drop` | `failure`), `weight_kg`, nullable `reps`, nullable `duration_sec` (`CHECK reps IS NOT NULL OR duration_sec IS NOT NULL`), `rpe`, `rest_sec`, `completed_ts_utc`, `notes`.
  - `WorkoutHrSample` (`workout_hr_samples`): composite PK `(session_id, measured_ts_utc)`, `bpm` (`30..240`), `hr_zone` (`1..5`).
- [ ] Auto-create tables in `ensure_schema_v2`, register in `EXPORTABLE_TABLES`, and extend `get_sync_version_token`.
- [ ] Create starter beginner catalog JSON/Python seed (~25–30 common gym machines & cardio equipment with `muscle_group`, `target_muscle`, `equipment_type`, `weight_basis`, and `form_cues`) with idempotent per-user seeding helper.
- [ ] Implement `core/src/core/queries/workouts.py`:
  - Per-exercise PRs (`max_weight`, `max_reps_at_weight`, Epley `1RM`), total volume (`weight_basis`-aware: `× 2` when `per_hand`), and double-progression readiness check.
  - Weekly completed working sets & tonnage rolled up by `muscle_group` and `target_muscle`.
  - Tanaka HR zone helper (`208 − 0.7 × age`, fallback `190 bpm`) and daily calorie reconciliation with overlapping `activity_15m` buckets (`max(watch_overlap_kcal, session.calories_burned)`).
- [ ] Write `pytest` unit tests covering schema creation, `ON DELETE SET NULL` plan deletion, timed sets, PR/volume math, calorie reconciliation, and seed idempotency.

## Acceptance Criteria
- Existing `v2` databases upgrade cleanly on startup with zero data loss.
- Deleting a `WorkoutPlan` leaves historical `WorkoutSession` and `WorkoutSessionItem` rows intact.

## Evidence & Artifacts
- [`story-12.3-backend-gate.txt`](./artifacts/story-12.3-backend-gate.txt) (`uv run pytest` 97/97 passing including `core/tests/test_workouts.py`)
