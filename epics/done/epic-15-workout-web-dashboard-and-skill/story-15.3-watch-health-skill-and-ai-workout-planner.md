# Story 15.3: `watch-health` Skill Integration, Health Report Workout Context & AI-Generated Plan Authoring

**Epic:** [Epic 15 — Web Dashboard `/workouts`, 24h Overlays & `watch-health` AI Planner](./README.md)  
**Status:** `Completed`

## Scope
Expose workout summaries, schedule adherence, per-machine PRs, and weekly muscle working sets in `core.queries.report.build_health_report`, and extend `skills/watch-health/` (`watch_api.py` + `SKILL.md`) so the AI health advisor can analyze training load alongside recovery/nutrition and save AI-generated workout plans (including `goal_description`, `purpose`, `form_cues`, and YouTube `demo_video_url` links) directly to the backend.

## Tasks
- [x] Extend `core/src/core/queries/report.py` (`build_health_report`) with a compact `workouts` section: recent sessions (type, duration, calories, avg/max HR), weekly schedule adherence, per-exercise PRs & rep drop-off trends, and weekly working sets per `muscle_group`/`target_muscle`.
- [x] Add `workouts` subcommands to `skills/watch-health/scripts/watch_api.py` (stdlib-only HTTP client per `D-014`/`D-015`):
  - `workouts summary` / `workouts volume` / `workouts plans` / `workouts exercises` (list or add/update exercise `form_cues` & YouTube `demo_video_url`)
  - `workouts save-plan --json <file_or_stdin>` (creates/updates `workout_exercises` with `form_cues`/`demo_video_url`, `workout_plans` with `source="ai_generated"` + `goal`/`goal_description`, `workout_plan_items` with `purpose`/targets, and optional `workout_schedule` slots via `/api/v1/workouts/*`).
  - `workouts schedule` (inspect or update recurring weekday splits and one-off `date_override` swaps).
- [x] Update `skills/watch-health/SKILL.md` (including the YAML frontmatter `description` so the skill auto-triggers on workout/gym/PR/split requests, while keeping docs concise per `D-015`) and `references/watch_reference.md`, then sync to `~/.gemini/config/skills/watch-health/`.
- [x] Write `pytest` tests for `build_health_report()` workout output and `watch_api.py workouts` HTTP payloads.

## Acceptance Criteria
- `watch-health` can inspect recent workouts, PRs, weekly muscle sets, and recovery/sleep state, and save a structured beginner or progression workout plan (with YouTube demo URLs) that immediately appears in `web_dashboard/` and syncs to `android_app/`.

## Evidence & Artifacts
- [`artifacts/story-15.3-backend-checks.txt`](./artifacts/story-15.3-backend-checks.txt) — `black --check`, `ruff check`, `mypy`, and `pytest` (`87/87` passing).
