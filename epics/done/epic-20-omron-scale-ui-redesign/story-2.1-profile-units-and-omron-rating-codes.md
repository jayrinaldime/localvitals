# Story 2.1: Independent Per-Profile Units & 4-Bit Omron Hardware Rating Codes

**Epic:** [Epic 2 — Omron Smart Scale UI Redesign, Independent Profile Units & Rating Badges](./README.md)  
**Scope:** `core/`, `web_dashboard/backend/`  
**Status:** `Completed`

## Scope
Add independent per-profile measurement unit columns (`weight_unit`, `height_unit`, `tape_unit`) to `users` (defaulting from `unit_system` for backwards compatibility), decode Omron's 4-bit hardware judgement codes (`Low / Normal / High / Very High`) in `omron_wlp.py` with historical backfill from `raw_payload_hex`, ensure `core.queries.body` handles mixed `Scale + Manual` weigh-ins cleanly (exposing `latest_scale_weight` + composition/segmental series even when the most recent weight log is manual), and expose the new fields in REST APIs and mobile sync.

## Tasks
- [x] **Independent Per-Profile Units (`core/`, `web_dashboard/backend/`):**
  - Add nullable additive columns `weight_unit` (`"kg" | "lb"`), `height_unit` (`"cm" | "ft_in"`), and `tape_unit` (`"cm" | "in"`) to `User` in `core/src/core/db/models.py` + `ensure_schema_v2` auto-migration (resolving defaults from `unit_system` when `NULL`).
  - Expose `weight_unit`, `height_unit`, and `tape_unit` in User Profile REST endpoints (`GET/POST/PATCH /api/v1/users*`), `BodyMetricsSummaryResponse`, and `/api/v1/sync/mobile/{push,pull}`.
- [x] **Omron 4-Bit Hardware Rating Codes (`core/src/core/ble/scales/omron_wlp.py`, `models.py`, `repository.py`):**
  - Decode the 4-bit Omron judgement codes (`0x0102`, `0x0109`, `0x010A`, `0x010F`, and bits `2..5` of bytes `28..41`) into clean enum strings (`"low" | "normal" | "high" | "very_high"` or `None`) for BMI, Body Fat %, Visceral Fat, Whole-Body Skeletal Muscle %, and Segmental Muscle / Subcutaneous Fat (`Arms / Trunk / Legs`).
  - Persist decoded rating fields on `body_composition_details` (or structured JSON column `ratings_json`) and extend `WatchRepository.backfill_omron_segmental_details()` to populate ratings from saved `raw_payload_hex`.
  - Include rating fields in `BodyCompositionDetailsDto` and `GET /api/v1/sync/mobile/pull`.
- [x] **Mixed-Mode & Composition Trend Queries (`core/src/core/queries/body.py`):**
  - Return `latest_scale_entry` alongside `latest_weight` so when a user logs a manual weight while traveling, `Scale Body Composition` and `Segmental Zones` continue showing the latest `ble_scale` reading with its own date stamp.
  - Return `composition_trend` (dated `ble_scale` points: `body_fat_pct`, `skeletal_muscle_pct`, `visceral_fat_level`, `bmr_kcal`, `lean_mass_kg`, `fat_mass_kg`, and 6 segmental percentages) + range deltas for segmental zones so Web and Android charts plot real scale series without zero-drops on manual dates.
  - Expose `last_sync_utc`, `attempts_today`, and `cooldown_until_utc` in `GET /api/v1/scales` for both Web `/device` and Android `Settings → Smart Scale`.
- [x] **Tests (`core/tests/`, `web_dashboard/backend/tests/`):**
  - Add golden 48-byte rating decode & backfill tests, mixed `Scale + Manual` query tests, and independent per-profile unit API/sync tests.

## Acceptance Criteria
- Switching `weight_unit`, `height_unit`, or `tape_unit` independently persists on `users` and syncs via `/api/v1/sync/mobile/pull` without altering stored canonical metric values (`kg` / `cm`).
- All 4-bit hardware rating codes decode accurately from golden 48-byte packets and backfill from `raw_payload_hex`.
- `GET /api/v1/body/summary` returns `latest_scale_entry`, `composition_trend`, segmental deltas, and ratings; `GET /api/v1/scales` returns live sync/cooldown/attempt metadata.
- `uv run pytest core/ web_dashboard/backend/`, `uv run ruff check .`, `uv run black --check .`, and `uv run mypy` pass.

## Evidence & Artifacts
- [`story-2.1-backend-verification.txt`](./artifacts/story-2.1-backend-verification.txt)
