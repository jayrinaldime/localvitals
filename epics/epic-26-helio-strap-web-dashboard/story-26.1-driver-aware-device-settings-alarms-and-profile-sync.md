# Story 26.1: Driver-Aware `/device` Sensor Settings, Sync Cadence &amp; Alarms UI

**Status:** `[ ]` Todo  
**Scope:** `web_dashboard/`

## Goal
Replace hardcoded 4-register `HK13` assumptions on `/device` with a capability- and schema-driven UI (`config_schema_json`) that renders full Helio Strap `HEALTH` settings, per-device sync cadence, and vibration alarm management while keeping `HK13_XXXX` controls identical.

## Implementation Tasks
1. **Backend API (`web_dashboard/backend/src/web_dashboard/routers/device.py`):**
   - Expose `driver_id`, `sync_interval_minutes`, and `config_schema` on `GET /api/v1/devices` and `GET /api/v1/device/config`.
   - Validate `PUT /api/v1/device/config` payloads against the device's `config_schema` (supporting both `HK13` and Helio Strap `HEALTH` booleans/enums) and add `PUT /api/v1/devices/{mac}/sync-interval`.
   - Add `GET / PUT / DELETE /api/v1/devices/{mac}/alarms` CRUD backed by `device_alarms` (reconciled on BLE sync via `AlarmModule` Mod `15`).
2. **Frontend `/device` UI (`web_dashboard/frontend/src/`):**
   - Upgrade `WatchConfigCard.tsx` to render controls dynamically from `config_schema` (toggles + enum selects for 1s/1m/5m/10m/30m HR, All-Day SpO2, Sleep SpO2/OSA, All-Day Stress, AFib, High/Low HR alerts, External HR Broadcast) with existing draft protection and `Synced` / `Pending` / `Drift` badges.
   - Add per-device **Sync Interval** selector (`15m` / `30m` / `60m`) and a **Vibration Alarms** panel for devices advertising alarm capability.

## Automated Unit Test &amp; Lint Criteria
- FastAPI router tests for schema-validated config updates, per-device sync interval updates, and alarm CRUD.
- Vitest tests for dynamic `WatchConfigCard` rendering across both `qcwireless_hk13` and `zepp_helio_strap` schemas + draft protection.
- Backend `pytest`/`ruff`/`black`/`mypy` + Frontend `vitest`/`biome`/`tsc`/`build` all green.

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-26-helio-strap-web-dashboard/artifacts/`.)*
