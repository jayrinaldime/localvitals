# Story 24.3: Multi-Watch `sync_server`, Per-Device Cadence &amp; `watchctl` CLI

**Status:** `[x]` Completed  
**Scope:** `sync_server/`, `cli/`, `docker-compose.yml`, `.env.template`

## Goal
Route all `sync_server` and `watchctl` watch operations through `WearableDriverRegistry`, add per-device sync interval scheduling with fault isolation under `_ble_lock`, and provide clean CLI onboarding for the Amazfit Helio Strap.

## Implementation Tasks
1. **Driver-Aware `sync_server` (`sync_server/src/sync_server/daemon.py` &amp; `ble_ops.py`):**
   - Include `driver_id` and `sync_interval_minutes` on `ActiveWatchTarget`.
   - Dispatch `scan_presence`, `sync_watch`, `find_device`, and `vibrate` via `WearableDriverRegistry` (passing `DeviceSecretStore` initialized from `BLE_SECRETS_DIR`).
   - Implement **per-device sync scheduling**: track `last_sync_attempt_utc` per `device_mac` so each watch syncs at its own `sync_interval_minutes` (e.g., `15 min` for Helio Strap, `30 min` for `HK13_XXXX`, falling back to `SYNC_INTERVAL_SEC`).
   - Enforce per-device try/except fault isolation under `_ble_lock` so a Helio Strap timeout or auth error never blocks `HK13_XXXX` or Omron scale syncs.
2. **Docker &amp; Environment (`docker-compose.yml`, `.env.template`):**
   - Document `BLE_SECRETS_DIR` (mounted `chmod 700` volume on `sync-server`) in `.env.template` and `docker-compose.yml`.
3. **CLI Onboarding &amp; Control (`cli/src/cli/main.py`):**
   - Extend `watchctl device add` with `--driver qcwireless_hk13|zepp_helio_strap`, `--sync-interval <min>`, and `--auth-key <hex>` (or interactive hidden prompt) saving the 16-byte key to `DeviceSecretStore`.
   - Route `watchctl sync`, `watchctl find`, and `watchctl device config` through `WearableDriverRegistry`.

## Automated Unit Test &amp; Lint Criteria
- Daemon tests verifying simultaneous `HK13_XXXX` (`30 min`) + `Helio Strap` (`15 min`) scheduling, independent intervals, and fault isolation when one driver raises.
- CLI tests for `watchctl device add --driver zepp_helio_strap` (auth key stored with `0o600`, never written to SQLite).
- `uv run pytest sync_server/ cli/ && uv run ruff check sync_server/ cli/ && uv run black --check sync_server/ cli/ && uv run mypy sync_server/ cli/`.

## Evidence &amp; Artifacts
- [`artifacts/story-24.1-24.3-verification.txt`](./artifacts/story-24.1-24.3-verification.txt) — Full `pytest` (118 passed), `ruff`, `black --check`, and `mypy` verification output including `sync_server/tests/test_multi_watch_cadence.py` and `cli/tests/test_helio_onboarding.py`.
