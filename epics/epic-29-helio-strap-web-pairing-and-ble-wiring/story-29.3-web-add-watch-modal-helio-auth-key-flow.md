# Story 29.3: Frontend `AddWatchModal` Helio Detection, `authKey` Prompt &amp; Manual Driver Selector

**Status:** `[ ]` Todo  
**Scope:** `web_dashboard/frontend/` (`AddWatchModal.tsx`, `api/types.ts`, `api/client.ts`)

## Goal
Update `AddWatchModal.tsx` so selecting or manually entering an **Amazfit Helio Strap** prompts for its 16-byte `authKey` (with validation and optional live BLE verification) and submits `driver_id = "zepp_helio_strap"`—while keeping `HK13_XXXX` pairing and `0xFF` history probe unchanged.

## Implementation Tasks
1. **API Types &amp; Client (`api/types.ts`, `api/client.ts`):**
   - Add `driver_id?: string` to `BleScanDevice` and `driver_id`, `auth_key`, `sync_interval_minutes` to `AssignDeviceRequest`.
   - Add `useUpdateDeviceAuthKey()` mutation calling `PUT /api/v1/devices/{mac}/auth-key`.
2. **BLE Scan Badges &amp; Manual Driver Selector (`AddWatchModal.tsx`):**
   - Display a `Helio Strap` badge on scanned rows where `d.driver_id === "zepp_helio_strap"`.
   - Add a **Watch Type / Driver** selector (`HK13 / QWatch Pro` vs `Amazfit Helio Strap`) in the Manual MAC Entry section.
3. **2-Step Helio Auth Key Prompt (`AddWatchModal.tsx`):**
   - When pairing a `zepp_helio_strap` device (from scan or manual entry), skip `bleProbe` (`HK13`-only) and open an **Auth Key step** inside the modal:
     - Masked/toggleable 32-hex-char input (accepting optional `0x` prefix, spaces, or dashes) with live client-side format validation.
     - Optional checkbox: *"Verify key over BLE now"* (calls backend ECDH verification; can be unchecked when pairing offline / strap is out of range).
     - Default `sync_interval_minutes = 15` for Helio Strap.
   - Keep `qcwireless_hk13` flow (`bleProbe` → optional `0xFF` reset → assign) completely unchanged.

## Automated Unit Test &amp; Lint Criteria
- Vitest tests for `AddWatchModal` covering: Helio scan selection opens auth-key step (skips `bleProbe`), invalid hex blocks submit, valid hex submits `driver_id="zepp_helio_strap"` + `auth_key`, and `HK13` still runs `bleProbe`.
- `cd web_dashboard/frontend && bun run test && bun run lint && bun run typecheck && bun run build`.

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-29-helio-strap-web-pairing-and-ble-wiring/artifacts/`.)*
