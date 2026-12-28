# Story 29.1: Backend BLE Scan `driver_id` Detection, Auth Key API &amp; `DeviceSecretStore` Wiring

**Status:** `[ ]` Todo  
**Scope:** `web_dashboard/backend/`, `core/src/core/queries/schemas.py`, `docker-compose.yml`

## Goal
Enable the `web_dashboard` backend to identify `zepp_helio_strap` devices during BLE scans, persist `driver_id` and write-only 16-byte `auth_key` secrets into `DeviceSecretStore` (`chmod 600`), and expose `has_auth_key: bool` (never the raw key) to the frontend.

## Implementation Tasks
1. **Docker &amp; Config (`docker-compose.yml`, `web_dashboard/backend/`):**
   - Pass `BLE_SECRETS_DIR: ${BLE_SECRETS_DIR:-/app/data/secrets}` to `web-dashboard` in `docker-compose.yml` (and `docker-compose.develop.yml` if present) and initialize a shared `DeviceSecretStore` on `app.state`.
2. **Driver-Aware BLE Scan (`ble_service.py`, `schemas.py`):**
   - Add `driver_id: str = "qcwireless_hk13"` to `BleScanDevice`.
   - Classify advertisements matching `"Amazfit Helio Strap"`, `"Stuttgart"`, or Huami service `0000fee0` as `driver_id = "zepp_helio_strap"`.
3. **Assign Device &amp; Auth Key Endpoints (`routers/users.py`, `routers/device.py`):**
   - Extend `AssignDeviceRequest` with `driver_id: str | None = None`, `sync_interval_minutes: int | None = None`, and write-only `auth_key: str | None = None`.
   - Validate 16-byte hex `auth_key` (accepting optional `0x` prefix / spaces / dashes), optionally run live Phase 2 ECDH verification, persist `driver_id` + `sync_interval_minutes` on `Device`, and write `zepp_<mac>.key` (`chmod 600`) via `DeviceSecretStore`.
   - Add `PUT /api/v1/devices/{device_mac}/auth-key` (accepts `{auth_key, verify_ble: bool = False}`, returns `{device_mac, has_auth_key: true, verified: bool}`) and `DELETE /api/v1/devices/{device_mac}/auth-key`.
   - Expose `has_auth_key: bool` on `AssignedDeviceSummary` (never returning the key bytes/hex).

## Automated Unit Test &amp; Lint Criteria
- FastAPI tests verifying `driver_id` scan classification, `POST /users/{id}/devices` saving `driver_id` + `0o600` keyfile without writing key to SQLite, `PUT /devices/{mac}/auth-key` validation (`422` on bad hex), and zero secret leakage in JSON responses.
- `uv run pytest web_dashboard/ core/ && uv run ruff check web_dashboard/ && uv run black --check web_dashboard/ && uv run mypy web_dashboard/`.

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-29-helio-strap-web-pairing-and-ble-wiring/artifacts/`.)*
