# Epic 15: Web Dashboard `/workouts`, 24h Overlays & `watch-health` AI Planner

**Status:** `Completed`

## Goal
Build the desktop `/workouts` analytics and Plan/Weekly Schedule Builder in `web_dashboard/`, overlay synced workout HR traces and calories on the 24h synchronized timeline, and integrate workout history, PRs, weekly muscle volume, and AI-generated plan authoring (including YouTube demo URLs) into `skills/watch-health/` and `watchctl`.

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 15.1](./story-15.1-web-workouts-history-prs-and-weekly-volume.md) | Web `/workouts` Page: Session History, Per-Machine PRs & Weekly Muscle/Sub-Muscle Volume Charts | `[x]` Completed |
| [Story 15.2](./story-15.2-web-plan-schedule-builder-and-24h-overlay.md) | Web Desktop Plan & Weekly Schedule Builder + 24h Synchronized Timeline Workout HR & Calorie Overlays | `[x]` Completed |
| [Story 15.3](./story-15.3-watch-health-skill-and-ai-workout-planner.md) | `watch-health` Skill Integration, Health Report Workout Context & AI-Generated Plan Authoring | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)
- [x] **Frontend (`web_dashboard/frontend/`):** Biome lint/format, `html-validate`, `tsc --noEmit`, and Vitest unit tests pass covering `/workouts` session detail, PR/volume ECharts configs, plan/schedule draft protection, and 24h timeline workout overlays.
- [x] **Backend & Skill (`core/` + `web_dashboard/` + `skills/watch-health/`):** `uv run pytest`, `uv run ruff check`, `uv run black --check`, and `uv run mypy` pass covering `build_health_report()` workout summaries, `watch_api.py workouts`, and AI plan creation endpoints.

## User Acceptance Criteria (End-to-End Desktop + Mobile + AI Verification)
- [ ] A workout logged offline on Android (both Treadmill live HR + Chest Bench Press `5/4/3` sets) syncs to the home server and appears on `/workouts` and on the 24h timeline with its HR overlay and calories.
- [ ] Creating/editing a Push/Pull/Cardio plan & weekly split on `web_dashboard/` (or generating one via `watch-health` with YouTube demo URLs) syncs down cleanly to the Android app on next foreground pull.
