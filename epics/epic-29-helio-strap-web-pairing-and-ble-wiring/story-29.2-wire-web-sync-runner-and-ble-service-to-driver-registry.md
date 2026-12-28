# Story 29.2: Wire Web `SyncJobManager` &amp; `BleOperationService` to `WearableDriverRegistry`

**Status:** `[ ]` Todo  
**Scope:** `web_dashboard/backend/` (`sync_runner.py`, `ble_service.py`, `routers/device.py`)

## Goal
Remove hardcoded `HK13_XXXX` (`WatchBLEClient`) assumptions from `web_dashboard/backend/` so clicking **Sync Now** or **Find Watch** on `/device` dispatches cleanly through `WearableDriverRegistry` for both `qcwireless_hk13` and `zepp_helio_strap`.

## Implementation Tasks
1. **Driver-Aware `SyncJobManager` (`sync_runner.py`):**
   - Look up `device.driver_id` from SQLite before connecting.
   - Dispatch sync via `WearableDriverRegistry.get(device.driver_id)` (passing `DeviceSecretStore` and `adapter=BLE_ADAPTER`) instead of directly instantiating `WatchBLEClient`.
   - Surface clear, actionable error messages when a `zepp_helio_strap` device has no saved `authKey` or fails Phase 2 ECDH auth.
2. **Driver-Aware `BleOperationService` (`ble_service.py` &amp; `routers/device.py`):**
   - Route `find_device()` (`POST /api/v1/device/find`) through `WearableDriverRegistry` (Mod `24` vibration for Helio Strap; `0x50` for `HK13_XXXX`).
   - Update `probe_history()` (`POST /api/v1/ble/probe`) to recognize `driver_id == "zepp_helio_strap"` and return `has_prior_data=False` cleanly without attempting `HK13` `0x15` history reads or `0xFF` factory reset.
   - Add `verify_helio_auth_key(mac, auth_key, os_address)` helper using `ZeppHelioStrapDriver` for optional live pairing verification.

## Automated Unit Test &amp; Lint Criteria
- Unit tests verifying `SyncJobManager` dispatches `qcwireless_hk13` vs `zepp_helio_strap` via `WearableDriverRegistry`, returns clear error on missing `authKey`, and `find_device` / `probe_history` handle both drivers cleanly.
- `uv run pytest web_dashboard/ && uv run ruff check web_dashboard/ && uv run black --check web_dashboard/ && uv run mypy web_dashboard/`.

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-29-helio-strap-web-pairing-and-ble-wiring/artifacts/`.)*
