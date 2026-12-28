# Story 29.4: Frontend `/device` Watch Card Driver Badge, Auth Key Status &amp; Update Key Modal

**Status:** `[ ]` Todo  
**Scope:** `web_dashboard/frontend/` (`DevicePage.tsx`, `components/device/AuthKeyModal.tsx`, `api/types.ts`)

## Goal
Surface clear driver identity and `authKey` readiness on paired watch cards in `/device`, and let users set or update a Helio Strap's 16-byte `authKey` at any time (e.g., for straps paired via Android or CLI before the server has the key).

## Implementation Tasks
1. **Driver Badge &amp; Auth Key Status Pill (`DevicePage.tsx`):**
   - Add `has_auth_key?: boolean` to `AssignedDeviceSummary` in `api/types.ts`.
   - Show a compact `Helio Strap` / `HK13` driver pill on each watch card.
   - For `zepp_helio_strap` devices, display an **`Auth Key Set`** (emerald) or **`Auth Key Missing`** (amber warning) pill with a quick **"Set Key" / "Update Key"** button.
2. **Update Auth Key Modal (`components/device/AuthKeyModal.tsx`):**
   - Masked 32-hex-char input (accepting `0x` prefix / spaces / dashes) + optional *"Verify over BLE now"* toggle + `PUT /api/v1/devices/{mac}/auth-key` mutation.
   - Invalidates `user-devices` query on success so the pill flips immediately to `Auth Key Set` (never displaying or storing the key in browser storage).
3. **Actionable Sync / Find Feedback (`DevicePage.tsx`):**
   - If `has_auth_key === false` on a selected Helio Strap, surface a clear inline hint linking directly to **Set Auth Key** before running **Sync Now** or **Find Watch**.

## Automated Unit Test &amp; Lint Criteria
- Vitest tests for `AuthKeyModal` validation/submission and `DevicePage` `has_auth_key` indicator rendering across Dark &amp; Light themes.
- `cd web_dashboard/frontend && bun run test && bun run lint && bun run typecheck && bun run build`.

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-29-helio-strap-web-pairing-and-ble-wiring/artifacts/`.)*
