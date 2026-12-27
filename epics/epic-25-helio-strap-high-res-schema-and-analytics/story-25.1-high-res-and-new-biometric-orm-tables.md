# Story 25.1: Additive High-Resolution &amp; New-Biometric ORM Tables

**Status:** `[x]` Completed  
**Scope:** `core/`

## Goal
Define additive SQLAlchemy 2.x ORM tables for high-resolution and Helio-exclusive biometric domains without altering any existing canonical table contracts or breaking SQLite/PostgreSQL portability.

## Implementation Tasks
1. **ORM Models (`core/src/core/db/models.py`):**
   - `HeartRate1m` (`heart_rate_1m`): `(user_id, source_device_mac, local_date, minute_index 0..1439)` → `avg_bpm`, `min_bpm`, `max_bpm`, `sample_count`, `bucket_ts_utc`, `tz_offset_min`.
   - `HeartRate1sBlock` (`heart_rate_1s_blocks`): `(user_id, source_device_mac, local_date, slot_index 0..287)` → `start_ts_utc`, `sample_count`, `bpm_blob` (lossless 300-byte packed 1 Hz block matching `0x57`, ~86 KB/day).
   - `Activity1m` (`activity_1m`): `(user_id, source_device_mac, local_date, minute_index)` → `steps`, `intensity`, `category_raw`, `wear_state` (`worn`/`nonwear`/`charging`/`sleep`).
   - `SpO2Reading` (`spo2_readings`): `(user_id, source_device_mac, measured_ts_utc)` → `local_date`, `spo2_pct`, `source` (`allday_5m`/`osa_overnight`/`spot`).
   - `Stress1m` (`stress_1m`): `(user_id, source_device_mac, local_date, minute_index)` → `stress_value`.
   - `SkinTemperature1m` (`skin_temperature_1m`): `(user_id, source_device_mac, local_date, minute_index)` → `temp_c`, `flags`.
   - `SleepRespiratoryRate` (`sleep_respiratory_rate`): `(user_id, source_device_mac, measured_ts_utc)` → `local_date`, `breaths_per_min`, `is_event`.
   - `DailyReadinessMetric` (`daily_readiness_metrics`): `(user_id, source_device_mac, local_date)` → `resting_hr_bpm`, `max_exercise_hr_bpm`, `pai_score`, `biocharge_score`, `overnight_hrv_rmssd`, `overnight_hrv_sdnn`, `osa_odi`, `osa_score`, `afib_event_count`, `avg_skin_temp_c`, `skin_temp_delta_c`.
   - `DeviceAlarm` (`device_alarms`): `(device_mac, alarm_slot)` → `hour`, `minute`, `repeat_mask`, `enabled`, `snooze`, `title`, `desired_state_json`, `applied_utc`, `deleted_utc`.
2. **Schema Auto-Creation &amp; Cache Token (`core/src/core/db/connection.py` &amp; `export.py`):**
   - Register all new tables in `ensure_schema_v2()`, `EXPORTABLE_TABLES`, and `get_sync_version_token()`.
3. **Repository Upserts (`core/src/core/db/repository.py`):**
   - Add idempotent natural-key upsert methods for each new table with `WriteStats` reporting.

## Automated Unit Test &amp; Lint Criteria
- ORM creation, constraint validation, idempotent upsert deduplication, and `get_sync_version_token()` change detection tests.
- `uv run pytest core/ && uv run ruff check core/ && uv run black --check core/ && uv run mypy core/`.

## Evidence &amp; Artifacts
- [`artifacts/story-25.1-25.3-verification.txt`](./artifacts/story-25.1-25.3-verification.txt) — Full `pytest`, `ruff`, `black`, and `mypy` verification log (`136 passed`, 0 mypy/ruff/black issues on Epic 25 files).
