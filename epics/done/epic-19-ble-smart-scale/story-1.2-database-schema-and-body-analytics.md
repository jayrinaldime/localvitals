# Story 1.2: `v003_ble_scale` Database Migration, Source-Aware Storage & Range Analytics

**Epic:** [Epic 1 — Bluetooth Smart Scale Integration](./README.md)  
**Phase:** Phase 2  
**Status:** `Completed`

## Scope
Add the backwards-compatible `v003_ble_scale` schema migration across SQLite and PostgreSQL, enforce source-aware storage (`manual` = Weight + BMI only; `ble_scale` = 14 hardware metrics + 9 derived metrics), add `users.birth_date`, `scale_slot_mappings`, and `scale_sync_settings`, and extend `core.queries.body` with range-aware comparisons (`1D`, `30D`, `90D`, `1Y`, `All`, custom) and weight distribution statistics (`Min`, `Max`, `Mean`, `Median`).

## Tasks
- [x] Add ORM updates in `core/src/core/db/models.py` and idempotent migration `core/src/core/db/migrations/v003_ble_scale.py` (SQLite + PostgreSQL):
  - `users`: add nullable `birth_date VARCHAR(10)` (`YYYY-MM-DD`, auto-syncing `birth_year`).
  - `devices`: add `device_type VARCHAR(24) DEFAULT 'watch'` (`'watch' | 'ble_scale'`) and nullable `driver_id VARCHAR(48)`.
  - `body_weight_logs`: add nullable `bmi`, `source_device_mac` (FK → `devices`), `scale_slot_index` (`1..4`), and partial unique index `uq_body_weight_scale_natural(user_id, source_device_mac, measured_ts_utc)` where `source_device_mac IS NOT NULL AND deleted_utc IS NULL`.
  - New table `body_composition_details` (1:1 PK/FK on `body_weight_logs.log_id` ON DELETE CASCADE) storing the remaining 12 hardware metrics + optional `raw_payload_hex`.
  - New table `scale_slot_mappings` (`device_mac`, `slot_index`, `user_id`, `ignore_before_utc`, `profile_synced_hash`, `profile_synced_utc`, `updated_utc`).
  - New table `scale_sync_settings` (`device_mac`, `sync_interval_minutes=30`, `post_data_cooldown_minutes=240`, `max_daily_attempts=8`, `attempts_today_date`, `attempts_today_count`, `last_attempt_utc`, `last_new_data_utc`, `cooldown_until_utc`, `updated_utc`).
- [x] Add repository methods in `core/src/core/db/repository.py` for:
  - Idempotent scale record ingestion (atomic `body_weight_logs` + `body_composition_details` upsert + `ignore_before_utc` filtering + `battery_readings` insert with `source='ble_scale'`).
  - Scale slot mapping CRUD, scale sync settings CRUD, and profile sync hash helper (`sha256(birth_date|sex|height_cm)`).
  - Enforcing that `manual` weight writes only persist `weight_kg`, optional `bmi`, and `notes` (never creating `body_composition_details`).
- [x] Extend `core.queries.body` (and `build_health_report()`) to:
  - Compute the 9 derived metrics (Fat Mass, Lean Mass, Skeletal Muscle Mass, Subcutaneous/Internal Fat Mass & %, FFMI, FMI, Muscle-to-Fat Ratio) **only** when `source == 'ble_scale'` / `body_composition_details` exists.
  - Compute range-aware comparisons (`1d`, `30d`, `90d`, `1y`, `all`, and custom `start_date`/`end_date`): `first -> latest` delta across all metrics (`1d` compares latest vs. previous day/reading) plus `min`, `max`, `mean`, and `median` weight statistics.
- [x] Add unit & migration tests in `core/tests/test_ble_scale_db_and_analytics.py`.

## Acceptance Criteria
- Migration `v003_ble_scale` upgrades an existing `v002` SQLite database cleanly with zero data loss and is idempotent on re-run.
- Re-ingesting the same 30-record EEPROM ring buffer produces `0` duplicate rows.
- `manual` records return `composition=None` and `derived=None`; `ble_scale` records return all 14 hardware + 9 derived metrics.
- `1d`, `30d`, `90d`, `1y`, and custom ranges compute accurate `first -> latest` deltas and `min`/`max`/`mean`/`median` weight stats.
- `uv run pytest core/`, `uv run ruff check core/`, `uv run black --check core/`, and `uv run mypy core/` pass.

## Evidence & Artifacts
- [`story-1.2-tests.txt`](./artifacts/story-1.2-tests.txt) — `uv run ruff check`, `uv run mypy`, and `uv run pytest core/tests/test_ble_scale_db_and_analytics.py core/tests/test_omron_wlp.py -v` (`9 passed`).
