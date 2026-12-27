# Epic 24: Amazfit Helio Strap — Core Wearable Driver, Multi-Watch `sync_server` &amp; CLI (Milestone 1)

**Status:** `Completed`

## Goal
Deliver **Milestone 1** end-to-end: introduce a clean `WearableDriverPort` + `WearableDriverRegistry` abstraction in `core/` (wrapping `HK13_XXXX` untouched), generalize `DeviceSecretStore`, implement `ZeppHelioStrapDriver` writing **canonical rollups** into existing health tables, and upgrade `sync_server/` + `cli/` with `driver_id`-routed multi-watch syncing and **per-device sync intervals** so both `HK13_XXXX` and the Amazfit Helio Strap sync automatically side by side.

> **Roadmap Spec:** [`roadmap/ble_amazfit_helio_strap.md`](../../roadmap/ble_amazfit_helio_strap.md)  
> **Depends On:** [Epic 23](../epic-23-helio-strap-protocol-and-decoders/README.md)  
> **Scope:** `core/` · `sync_server/` · `cli/` · `docker-compose.yml` · `.env.template`

---

## Story Dependency Flow

```mermaid
flowchart LR
    S1["Story 24.1<br/>WearableDriverRegistry,<br/>DeviceSecretStore &amp; HK13 Wrapper"] --> S2["Story 24.2<br/>ZeppHelioStrapDriver &amp;<br/>Canonical Rollup Sync"]
    S2 --> S3["Story 24.3<br/>Multi-Watch sync_server,<br/>Per-Device Cadence &amp; CLI"]
```

## Stories

| Story | Scope | Title | Status |
| --- | --- | --- | --- |
| [Story 24.1](./story-24.1-wearable-driver-registry-and-secret-store.md) | `core/` | `WearableDriverPort` / `WearableDriverRegistry`, `DeviceSecretStore` &amp; Zero-Regression `QcWirelessHk13Driver` Wrapper | `[x]` Completed |
| [Story 24.2](./story-24.2-zepp-helio-strap-ble-driver-and-canonical-sync.md) | `core/` | `ZeppHelioStrapDriver` (Channel V2, B-163 ECDH, GDSP Mod `75`), Canonical Rollups &amp; `HelioStrapVirtualTwin` Tests | `[x]` Completed |
| [Story 24.3](./story-24.3-multi-watch-sync-server-per-device-cadence-and-cli.md) | `sync_server/`, `cli/`, Docker | `driver_id`-Routed Multi-Watch `sync_server`, Per-Device Sync Interval &amp; `watchctl` Onboarding | `[x]` Completed |

---

## Automated Verification Gate
- `uv run pytest` (including `HK13` golden regression tests + `HelioStrapVirtualTwin` + multi-watch coexistence tests)
- `uv run ruff check . && uv run black --check . && uv run mypy core/ cli/ sync_server/`

## User Acceptance Criteria (Milestone 1)
- [ ] Onboard Amazfit Helio Strap via `watchctl device add --driver zepp_helio_strap` with `authKey` stored in `chmod 600` secrets dir.
- [ ] Run `watchctl sync` and `watchctl find` on both `HK13_XXXX` and Helio Strap with zero regressions to `HK13_XXXX`.
- [ ] Verify `sync_server` syncs both watches sequentially under `_ble_lock` at independent per-device intervals (e.g., `15 min` Helio, `30 min` HK13) and publishes Home Assistant MQTT entities.
- [ ] Confirm Helio Strap data merges cleanly in `web_dashboard` (Today, Trends, Energy Score) and `health-coach` report.
