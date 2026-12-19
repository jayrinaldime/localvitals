# Story 8.2: Diet REST API, Mobile Bidirectional Sync & Lookup Proxy (`web_dashboard/`)

**Epic:** [Epic 8 — Diet Core Schema, Sync API & Android Offline Data Layer](./README.md)  
**Status:** `Completed`

## Scope
Expose `/api/v1/diet/*` CRUD & analytics endpoints, extend `/api/v1/sync/mobile/push` and `/api/v1/sync/mobile/pull` for all diet tables, add optional `#alcohol` auto-tagging in `daily_notes`, and provide optional server-side Open Food Facts / Vision AI proxy endpoints.

## Tasks
- [x] Add Pydantic v2 schemas and FastAPI router (`web_dashboard/backend/.../routes/diet.py`):
  - `GET /api/v1/diet/day`, `GET /api/v1/diet/range`, `GET/PUT /api/v1/diet/goals`
  - `GET/POST/PUT/DELETE /api/v1/diet/entries` + `POST /api/v1/diet/entries/copy-yesterday`
  - `GET/POST/PUT/DELETE /api/v1/diet/foods` (smart ranking & `favorites_only`)
  - `GET/POST/PUT/DELETE /api/v1/diet/combos`
  - `POST/DELETE /api/v1/diet/water`
- [x] Extend `/api/v1/sync/mobile/push` and `/api/v1/sync/mobile/pull` with `food_items`, `meal_combos`, `meal_combo_items`, `nutrition_goals`, `meal_entries`, and `water_logs` using LWW (`updated_utc`) + `deleted_utc` tombstones.
- [x] Implement optional alcohol auto-tagging: when a `meal_entry` with `alcohol_kcal > 0` is saved, idempotently append `"alcohol"` to `daily_notes.tags_json` for that `local_date`.
- [x] Add optional lookup/AI endpoints (cleanly disabled when unconfigured):
  - `GET /api/v1/diet/barcode/{code}` (local catalog → self-hosted/live Open Food Facts → cache in `food_items`).
  - `POST /api/v1/diet/estimate-text` and `POST /api/v1/diet/estimate-photo` (forwarding to configured self-hosted Ollama / opt-in VLM endpoint).
- [x] Write `pytest` + `httpx` integration tests for all routes, Bearer auth, and mobile sync convergence.

## Acceptance Criteria
- All `/api/v1/diet/*` routes enforce `WATCH_API_TOKEN` and profile scoping.
- Offline mobile edits and web edits converge identically via `push`/`pull` with zero duplicates.

## Evidence & Artifacts
- [`artifacts/story-8.2-backend-diet-tests.log`](./artifacts/story-8.2-backend-diet-tests.log) — `uv run pytest -v` (89 passed across `core/`, `web_dashboard/`, `sync_server/`), plus `ruff`, `black`, and `mypy` clean.
