# Epic 29: Amazfit Helio Strap — Web Dashboard Pairing, Auth Key &amp; Backend BLE Driver Wiring

**Status:** `Completed`

## Goal
Close the web-side integration gaps discovered during live `v0.2.0` testing on `/device`:
1. **End-to-End Web Pairing &amp; Auth Key Flow:** Detect `zepp_helio_strap` during BLE scan (and allow selecting it for manual MAC entry), prompt for the 16-byte `authKey` in `AddWatchModal`, persist it securely via `DeviceSecretStore` (`chmod 600`, never in SQLite/API responses), and provide a **"Set / Update Auth Key"** modal on paired Helio Strap cards.
2. **Driver-Aware Web Backend BLE Operations:** Wire `web_dashboard/backend/` (`sync_runner.py`, `ble_service.py`, `routers/users.py`, `routers/device.py`) to `WearableDriverRegistry` + `DeviceSecretStore` so **"Sync Now"** and **"Find Watch"** on `/device` work for both `HK13_XXXX` and Amazfit Helio Strap.

> **Roadmap Spec:** [`roadmap/ble_amazfit_helio_strap.md`](../../roadmap/ble_amazfit_helio_strap.md)  
> **Depends On:** [Epic 26](../epic-26-helio-strap-web-dashboard/README.md)  
> **Scope:** `web_dashboard/` · `docker-compose.yml`

---

## Root Cause Summary (`v0.2.0` Web `/device` Audit)
- Epic 26 already wired `WatchConfigCard.tsx` (dynamic `config_schema`), `DeviceAlarmsCard.tsx`, per-device `sync_interval_minutes`, and `IntradayStack.tsx` (1-min HR, Skin Temp, Respiratory Rate, Readiness).
- **Unwired gaps:**
  1. `POST /api/v1/ble/scan` (`ble_service.py`) does not classify scanned devices by `driver_id` (`zepp_helio_strap` vs `qcwireless_hk13`).
  2. `AddWatchModal.tsx` has no `authKey` input step and no driver selector—clicking **Pair** runs `HK13` `bleProbe` and assigns the strap with `driver_id = NULL` (`qcwireless_hk13`).
  3. `POST /api/v1/users/{id}/devices` does not accept `driver_id` or write-only `auth_key`, and there is no `PUT /api/v1/devices/{mac}/auth-key` endpoint or `has_auth_key` status flag.
  4. `web_dashboard/backend/src/web_dashboard/sync_runner.py` still hardcodes `WatchBLEClient` (`HK13_XXXX`) instead of dispatching through `WearableDriverRegistry`, and `docker-compose.yml` does not explicitly pass `BLE_SECRETS_DIR` to `web-dashboard`.

---

## Story Dependency Flow

```mermaid
flowchart LR
    S1["Story 29.1<br/>Scan driver_id, Auth Key API<br/>&amp; DeviceSecretStore Wiring"] --> S3["Story 29.3<br/>AddWatchModal Helio Pairing<br/>&amp; authKey Prompt"]
    S1 --> S4["Story 29.4<br/>/device Auth Key Status<br/>&amp; Update Key Modal"]
    S2["Story 29.2<br/>Wire sync_runner &amp; ble_service<br/>to WearableDriverRegistry"] --> S3
    S2 --> S4
```

## Stories

| Story | Scope | Title | Status |
| --- | --- | --- | --- |
| [Story 29.1](./story-29.1-web-backend-scan-driver-and-auth-key-api.md) | `web_dashboard/backend/`, Docker | Backend BLE Scan `driver_id` Detection, `POST /users/{id}/devices` + `PUT /devices/{mac}/auth-key` &amp; `DeviceSecretStore` Wiring | `[x]` Completed |
| [Story 29.2](./story-29.2-wire-web-sync-runner-and-ble-service-to-driver-registry.md) | `web_dashboard/backend/` | Wire `SyncJobManager` (`sync_runner.py`) &amp; `BleOperationService` (`find_device`, `probe_history`) to `WearableDriverRegistry` | `[x]` Completed |
| [Story 29.3](./story-29.3-web-add-watch-modal-helio-auth-key-flow.md) | `web_dashboard/frontend/` | Frontend `AddWatchModal` Helio Detection, 16-Byte `authKey` Prompt + Verify &amp; Manual Driver Selector | `[x]` Completed |
| [Story 29.4](./story-29.4-web-device-card-auth-key-status-and-update-modal.md) | `web_dashboard/frontend/` | Frontend `/device` Watch Card Driver Badge, `Auth Key` Status Pill &amp; Update Auth Key Modal | `[x]` Completed |

---

## Automated Verification Gate
- Backend: `uv run pytest web_dashboard/ && uv run ruff check web_dashboard/ && uv run black --check web_dashboard/ && uv run mypy web_dashboard/`
- Frontend: `cd web_dashboard/frontend && bun run test && bun run lint && bun run typecheck && bun run build`

## User Acceptance Criteria (Web `/device`)
- [ ] Clicking **Add Watch → Scan BLE** detects **Amazfit Helio Strap** with a `Helio Strap` badge; clicking **Pair** prompts for the 16-byte `authKey`, saves it to `BLE_SECRETS_DIR` (`chmod 600`), and assigns the watch with `driver_id = "zepp_helio_strap"`.
- [ ] Manual MAC entry allows choosing `Amazfit Helio Strap` and entering the `authKey`.
- [ ] Clicking **Sync Now** and **Find Watch** on `/device` works for both `HK13_XXXX` and Amazfit Helio Strap.
- [ ] Paired Helio Strap cards show `Auth Key Set` / `Auth Key Missing` and allow updating the key without exposing the saved secret.
