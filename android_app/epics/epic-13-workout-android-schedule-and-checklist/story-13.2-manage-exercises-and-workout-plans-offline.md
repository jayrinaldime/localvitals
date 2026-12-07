# Story 13.2: Offline Exercise Catalog (Beginner Seed + Custom CRUD) & Workout Plan Builder

**Epic:** [Epic 13 — Android `Workout` Tab, Weekly Split Schedule & Active Session Checklist](./README.md)  
**Status:** `Completed`

## Scope
Enable users to manage exercises/gym machines and create/edit reusable workout plans 100% offline on Android (including first-launch seeding of the ~25–30 beginner commercial gym machine catalog and editing AI-generated plans).

## Tasks
- [ ] Bundle the ~25–30 starter beginner commercial gym machine catalog JSON in `app/src/main/assets/` and implement idempotent first-launch (and one-tap import) seeding into `workout_exercises` (pre-populated with `muscle_group`, `target_muscle`, `equipment_type`, `weight_basis`, and inline `form_cues`).
- [ ] Build `ExerciseManagerSheet` / `ExerciseEditorScreen`:
  - Search & filter by `muscle_group` / `equipment_type`, soft-archive (`is_archived`), and create/edit custom exercises or individual gym machines (`name`, `muscle_group`, optional `target_muscle`, `equipment_type`, `weight_basis` = `total` | `per_hand` | `bodyweight`, `machine_notes`, `form_cues`, and optional `https://`-validated `demo_video_url` YouTube link).
- [ ] Build `WorkoutPlanBuilderScreen` (`WorkoutPlanViewModel`):
  - Create/edit manual or AI-generated plans (`name`, `workout_type` = `strength` | `cardio` | `mixed`, `goal` category, plain-English `goal_description`, ordered exercise list).
  - Configure per-item `purpose` ("why this exercise"), strength targets (`target_sets`, `target_reps_min/max`, `target_weight_kg`, `rest_sec`), or cardio targets (`target_duration_sec`, `target_distance_m`, `target_hr_zone`), with reorder and soft-delete (`deleted_utc`).
- [ ] Write JVM unit tests for starter catalog seeding, `https://` URL validation, unit-aware target weight conversion (`kg`/`lb`), and offline CRUD + tombstone soft-deletes.

## Acceptance Criteria
- New users immediately see ~25–30 beginner machines without manual setup and can create custom machines + multi-exercise plans completely offline.
- AI-generated plans pulled from the server open and edit identically to manually created plans.

## Evidence & Artifacts
- [`artifacts/story-13.1-13.3-verification.log`](./artifacts/story-13.1-13.3-verification.log) (`ktlintCheck`, `detekt`, `testDebugUnitTest` 193/193, `lintDebug`, `assembleDebug`)
