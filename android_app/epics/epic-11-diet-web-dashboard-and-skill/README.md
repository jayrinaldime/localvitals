# Epic 11: Web Dashboard `/diet`, 24h Meal Markers & `watch-health` Skill

**Status:** `Todo`

## Goal
Deliver the desktop `/diet` analytics & logging page in `web_dashboard/`, overlay timestamped meal markers onto the synchronized 24h biometric timeline (HR, Sleep, optional CGM/BGM glucose), and expose diet summaries, Adaptive TDEE, and logging commands to `skills/watch-health/` and `cli/` (`watchctl diet`).

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 11.1](./story-11.1-web-diet-page-and-goal-settings.md) | Web `/diet` Page, Goal Mode Settings & Calorie Balance Charts | `[ ]` Todo |
| [Story 11.2](./story-11.2-24h-meal-markers-and-food-library.md) | 24h Synchronized Timeline Meal Markers & Desktop Food Library | `[ ]` Todo |
| [Story 11.3](./story-11.3-watch-health-skill-and-cli-integration.md) | `watch-health` Skill Integration, Health Report & `watchctl diet` CLI | `[ ]` Todo |

## Automated Verification Gate
- [ ] **Frontend (`web_dashboard/frontend/`):** Biome lint/format, `tsc --noEmit`, `html-validate`, and Vitest unit tests pass.
- [ ] **Backend & Skill (`core/`, `web_dashboard/`, `cli/`, `skills/watch-health/`):** `uv run pytest`, `uv run ruff check`, `uv run black --check`, and `uv run mypy` pass.
