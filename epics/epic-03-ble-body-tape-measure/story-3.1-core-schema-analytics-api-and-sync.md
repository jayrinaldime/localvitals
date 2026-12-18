# Story 3.1: Core Tape Schema, Derived Ratios & Biggest Impact Analytics, CRUD API & Mobile Sync

**Epic:** [Epic 3 — Bluetooth Smart Body Tape Measure (Renpho `R-Y002`)](./README.md)  
**Scope:** `core/`, `web_dashboard/backend/`  
**Status:** `Completed`

## Scope
Build the shared database models, longitudinal circumference analytics, REST CRUD endpoints, and bidirectional mobile sync contract for dated body measurement sessions (`12` standard hardware parts + `6` custom slots `custom_1..6`), custom part labels, and per-profile measurement filter presets.

## Tasks
- [x] **ORM Models & Schema Migration (`core/src/core/db/models.py`, `connection.py`, `repository.py`):**
  - Add `body_measurement_sessions` (`client_uuid`, `user_id`, `measured_ts_utc`, `local_date`, `source` = `ble_tape_measure` | `manual`, `source_device_mac`, `notes`, `created_utc`, `updated_utc`, `deleted_utc`) and `body_measurements` (`client_uuid`, `session_client_uuid`, `user_id`, `part_key` = `neck..left_calf` | `custom_1..custom_6`, `value_cm` canonical metric, `source`, `created_utc`, `updated_utc`, `deleted_utc`).
  - Persist per-profile `custom_1..6` part labels (e.g., `Head`, `L Forearm`, `R Forearm`) and per-profile measurement filter presets (e.g., `Arm Day`, `Core`) on user profile preferences / dedicated table, synced cleanly with Android & Web.
  - Auto-create new tables in `ensure_schema_v2`, register in `EXPORTABLE_TABLES`, and include them in `get_sync_version_token`.
- [x] **Circumference & Physique Analytics (`core/src/core/queries/body.py`, `report.py`):**
  - Compute range-aware (`1d`, `30d`, `90d`, `1y`, `all`) latest snapshot, start→latest deltas (`1d` = latest vs. previous), per-part time-series trends, **Waist-to-Height Ratio (WHtR)**, **Waist-to-Hip Ratio (WHR)**, **Chest/Shoulder-to-Waist Ratio**, **Left/Right Limb Symmetry** (`R − L` for Biceps, Thighs, Calves), **U.S. Navy Body Fat %** estimate (using neck, waist, hip, height, sex), and **"Biggest Impact"** ranked `%` & absolute change list over the selected window.
  - Expose latest circumferences, 30D/90D deltas, WHtR/WHR, and limb symmetry in `build_health_report()`.
- [x] **REST CRUD & Bidirectional Mobile Sync (`web_dashboard/backend/`, `core/src/core/sync/mobile.py`):**
  - Add `/api/v1/body/measurements` (`GET` summary & sessions, `POST` create session, `PATCH /{session_id}` update session/parts, `DELETE /{session_id}` soft-delete tombstone) and custom part label / preset endpoints.
  - Extend `POST /api/v1/sync/mobile/push` and `GET /api/v1/sync/mobile/pull` with `body_measurement_sessions`, `body_measurements`, custom part labels, and presets using LWW (`updated_utc`) and `deleted_utc` tombstones.
- [x] **Tests (`core/tests/`, `web_dashboard/backend/tests/`):**
  - Unit tests for canonical `cm` storage, WHtR/WHR/Navy BF%/Limb Symmetry/Biggest Impact math, `1d..all` deltas, CRUD endpoints, and mobile push/pull round-trip with tombstones.

## Acceptance Criteria
- All 12 standard parts + `custom_1..6` persist canonically in `cm` with soft-delete tombstones and zero duplicates across overlapping syncs.
- `GET /api/v1/body/measurements/summary` returns latest snapshot, deltas, trends, ratios, limb symmetry, Navy BF%, and Biggest Impact ranking for `1d | 30d | 90d | 1y | all`.
- `uv run pytest core/ web_dashboard/backend/`, `uv run ruff check .`, `uv run black --check .`, and `uv run mypy` pass.

## Evidence & Artifacts
- [`story-3.1-backend-tests.log`](./artifacts/story-3.1-backend-tests.log) — `uv run pytest core/tests/ web_dashboard/backend/tests/` (`104 passed`), plus `ruff check`, `black --check`, and `mypy` green.
