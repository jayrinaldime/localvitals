# Story 11.3: `watch-health` Skill Integration, Health Report & `watchctl diet` CLI

**Epic:** [Epic 11 — Web Dashboard `/diet`, 24h Meal Markers & `watch-health` Skill](./README.md)  
**Status:** `Completed`

## Scope
Expose diet summaries, macro adherence, and Weekly Adaptive TDEE in `core.queries.report.build_health_report`, add backend-only diet commands to `skills/watch-health/scripts/watch_api.py`, and add `watchctl diet` CLI commands in `cli/`.

## Tasks
- [ ] Extend `build_health_report` (`core/src/core/queries/report.py`) with a compact `diet_summary` block: active `goal_type`, daily target vs. 7D/30D avg intake & protein, Weekly Adaptive TDEE, calorie balance, alcohol days, and recent meal highlights.
- [ ] Add `diet` subcommands to `skills/watch-health/scripts/watch_api.py` (stdlib HTTP only, per `D-015`):
  - `watch_api.py diet summary [--days 7]`
  - `watch_api.py diet log --meal lunch --name "..." --kcal 520 [--protein 40 --carbs 50 --fat 15]`
  - `watch_api.py diet goals [--goal-type fat_loss --kcal 2000 --protein 155]`
- [ ] Update `skills/watch-health/SKILL.md` and `references/watch_reference.md` concisely (keeping internal implementation details out per `D-015`) and sync to `~/.gemini/config/skills/watch-health/`.
- [ ] Add `watchctl diet` subcommands (`summary`, `log`, `goals`, `foods`) in `cli/src/cli/` honoring `--user`.
- [ ] Add `pytest` tests for `build_health_report` diet fields, `watch_api.py diet` CLI parsing, and `watchctl diet`.

## Acceptance Criteria
- `watch-health` can correlate daily calorie/protein adherence and Adaptive TDEE with weight progression, gym workouts, sleep, and recovery via the HTTP API alone.
- `watchctl diet` operates cleanly on the local DB with `--user` scoping.

## Evidence & Artifacts
- [`artifacts/story-11.3-python-checks.txt`](./artifacts/story-11.3-python-checks.txt) — `black --check`, `ruff check`, `mypy`, and `pytest` (`91/91` tests passing).
