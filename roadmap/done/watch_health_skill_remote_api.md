# Feature: Remote API Support for `watch-health` Skill

> **Status:** Implemented (`D-014`)  
> **Target Component:** `watch-health` Antigravity skill + `web_dashboard/` + `core/`  
> **Related Decisions:** [`decisions.md`](../../decisions.md) (`D-007`, `D-010`, `D-013`, `D-014`)

---

## Problem Statement

Currently, the global `watch-health` skill (`~/.gemini/config/skills/watch-health/scripts/health_report.py`) imports `core` directly and reads from a local SQLite file (`data/watch_health.db`), while invoking local `watchctl` for BLE commands.

This has two limitations:
1. **Local-only access:** It only works when the database file is on the same machine as the agent, rather than querying the always-on home server remotely.
2. **Tight DB coupling:** Connecting directly to a database file/driver couples the skill to the storage backend, even though the server database can be any SQLAlchemy-supported RDBMS (SQLite, PostgreSQL, MySQL, etc.).

---

## Goal

Update the `watch-health` skill to talk to the **backend HTTP API** (e.g., `web_dashboard` FastAPI server) instead of querying the database directly, making the skill **storage-agnostic** and **remote-capable** across devices.

---

## Planned Capabilities

1. **HTTP API Client Mode in `watch-health`:**
   - Configure the skill via environment variables (e.g., `WATCH_API_URL`, optional auth token) to fetch health snapshots, intraday data, daily summaries, multi-day trends, correlations, and `daily_notes` from the backend REST API (`/api/v1/...`).
   - Decouple the skill from any specific database engine (SQLite, PostgreSQL, MySQL, etc.) by relying strictly on the backend API contract.
2. **Optional Remote Device Control / Sync Triggers:**
   - Route supported watch actions (e.g., trigger sync, Find Device / vibrate, view/update desired sensor configs) through backend API endpoints or home-server bridges when operating remotely, while retaining direct local `watchctl` BLE fallback when the watch is nearby.
3. **Graceful Local Fallback:**
   - Keep an optional local mode (or auto-fallback) for offline/development use when no remote `WATCH_API_URL` is configured.

---

## Open Design Questions

- **API Endpoint Parity:** Audit whether `web_dashboard`'s existing `/api/v1/*` endpoints already return everything `health_report.py` needs (e.g., compact LLM-friendly summary + trends + baseline/anomaly payloads), or add a dedicated `/api/v1/health-report` endpoint.
- **Authentication & Transport:** Securing remote API access (e.g., private VPN / LAN + bearer API token via environment variable).
- **Remote Watch Actions:** Whether remote control commands (`find`, `sync`, sensor config updates) should be exposed via `web_dashboard` → `sync_server` (shared DB / MQTT) or a dedicated control API.
