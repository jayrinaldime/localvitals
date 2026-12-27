# Story 24.1: `WearableDriverPort`, `DeviceSecretStore` &amp; `QcWirelessHk13Driver` Wrapper

**Status:** `[x]` Completed  
**Scope:** `core/`

## Goal
Establish the pluggable wearable driver boundary in `core/` so multiple smartwatch/strap protocols coexist cleanly without altering any `HK13_XXXX` wire behavior.

## Implementation Tasks
1. **Generalize Secret Store (`core/src/core/ble/secret_store.py`):**
   - Extract `DeviceSecretStore(secrets_dir)` supporting per-driver prefixes (`scale_<mac>.key`, `zepp_<mac>.key`) with `chmod 700` dir / `chmod 600` keyfiles.
   - Keep `ScaleSecretStore` in `core/src/core/ble/scales/secret_store.py` as a backwards-compatible subclass/alias.
2. **Additive Device Twin Columns (`core/src/core/db/models.py` + `connection.py`):**
   - Add nullable additive columns to `Device`: `config_schema_json` (`Text`), `sync_interval_minutes` (`Integer`, default `NULL` → falls back to server default `30`), and `last_gdsp_cursors_json` (`Text`, per-stream incremental timestamps).
   - Auto-apply additive `ALTER TABLE` columns in `ensure_schema_v2()` cleanly on existing databases.
3. **Wearable Driver Port &amp; Registry (`core/src/core/ble/wearables/`):**
   - Define `WearableDriverPort` (`driver_id`, `scan_presence`, `sync`, `find_device`, `vibrate`, `config_schema`).
   - Implement `WearableDriverRegistry` mapping `driver_id` (`None` / `"qcwireless_hk13"` → `QcWirelessHk13Driver`, `"zepp_helio_strap"` → `ZeppHelioStrapDriver`).
   - Implement `QcWirelessHk13Driver` wrapping existing `WatchBLEClient`, `SyncEngine`, and `0x50`/`0x72` commands **untouched**.

## Automated Unit Test &amp; Lint Criteria
- `DeviceSecretStore` round-trip, permission (`0o600`), and `ScaleSecretStore` backwards-compatibility tests.
- `ensure_schema_v2()` additive column upgrade test on an existing SQLite DB.
- `WearableDriverRegistry` resolution tests (`None` → `qcwireless_hk13`, unknown driver raises clear error).
- Full existing `core/tests/` suite passes with zero regressions.
- `uv run pytest core/ && uv run ruff check core/ && uv run black --check core/ && uv run mypy core/`.

## Evidence &amp; Artifacts
- [`artifacts/story-24.1-24.3-verification.txt`](./artifacts/story-24.1-24.3-verification.txt) — Full `pytest` (118 passed), `ruff`, `black --check`, and `mypy` verification output including `core/tests/test_wearable_driver_registry.py`.
