# Epic 11: Web Dashboard `/diet`, 24h Meal Markers & `watch-health` Skill

**Status:** `Completed`

## Goal
Deliver the desktop `/diet` analytics & logging page in `web_dashboard/`, overlay timestamped meal markers onto the synchronized 24h biometric timeline (HR, Sleep, optional CGM/BGM glucose), and expose diet summaries, Adaptive TDEE, and logging commands to `skills/watch-health/` and `cli/` (`watchctl diet`).

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 11.1](./story-11.1-web-diet-page-and-goal-settings.md) | Web `/diet` Page, Goal Mode Settings & Calorie Balance Charts | `[x]` Completed |
| [Story 11.2](./story-11.2-24h-meal-markers-and-food-library.md) | 24h Synchronized Timeline Meal Markers & Desktop Food Library | `[x]` Completed |
| [Story 11.3](./story-11.3-watch-health-skill-and-cli-integration.md) | `watch-health` Skill Integration, Health Report & `watchctl diet` CLI | `[x]` Completed |

## Automated Verification Gate
- [x] **Frontend (`web_dashboard/frontend/`):** Biome lint/format, `tsc --noEmit`, `html-validate`, and Vitest unit tests pass.
- [x] **Backend & Skill (`core/`, `web_dashboard/`, `cli/`, `skills/watch-health/`):** `uv run pytest`, `uv run ruff check`, `uv run black --check`, and `uv run mypy` pass.
