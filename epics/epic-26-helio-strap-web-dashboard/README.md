# Epic 26: Amazfit Helio Strap — Web Dashboard Dynamic Controls &amp; High-Res Charts (Milestone 2)

**Status:** `Completed`

## Goal
Upgrade `web_dashboard/` (FastAPI backend + React/TypeScript/ECharts frontend) to support **driver-aware Watch Sensor Settings, per-device sync cadence, and vibration alarms** on `/device`, render **1-minute zoomable intraday charts** (with seamless 5-minute fallback for `HK13_XXXX`), and visualize **Skin Temperature, Overnight Respiratory Rate, PAI/BioCharge, OSA, and Auto-Detected Workouts**.

> **Roadmap Spec:** [`roadmap/ble_amazfit_helio_strap.md`](../../roadmap/ble_amazfit_helio_strap.md)  
> **Depends On:** [Epic 25](../epic-25-helio-strap-high-res-schema-and-analytics/README.md)  
> **Scope:** `web_dashboard/`

---

## Story Dependency Flow

```mermaid
flowchart LR
    S1["Story 26.1<br/>Driver-Aware /device Settings,<br/>Sync Cadence &amp; Alarms UI"] --> S2["Story 26.2<br/>1-Min Intraday, Skin Temp,<br/>Readiness &amp; Auto-Workout UI"]
```

## Stories

| Story | Scope | Title | Status |
| --- | --- | --- | --- |
| [Story 26.1](./story-26.1-driver-aware-device-settings-alarms-and-profile-sync.md) | `web_dashboard/` | Driver-Aware `/device` Sensor Settings (from `config_schema_json`), Per-Device Sync Interval &amp; Vibration Alarms UI | `[x]` Completed |
| [Story 26.2](./story-26.2-high-res-intraday-skin-temp-and-readiness-ui.md) | `web_dashboard/` | 1-Min Intraday Zoom, Skin Temp &amp; Respiratory Rate Tracks, PAI/BioCharge Badges &amp; Auto-Workout Detail UI | `[x]` Completed |

---

## Automated Verification Gate
- Backend: `uv run pytest web_dashboard/ && uv run ruff check web_dashboard/ && uv run black --check web_dashboard/ && uv run mypy web_dashboard/`
- Frontend: `cd web_dashboard/frontend && bun run test && bun run lint && bun run typecheck && bun run build`

## User Acceptance Criteria
- [ ] On `/device`, both `HK13_XXXX` and Amazfit Helio Strap appear with driver-specific Sensor Settings, independent sync cadence controls, and working Find Device buttons.
- [ ] Helio Strap vibration alarms can be added, toggled, and deleted from `/device` and reconcile on next BLE sync.
- [ ] Today's 24h timeline renders 1-min HR (with min/max band), Skin Temperature, and Overnight Respiratory Rate for Helio Strap days, while historical `HK13_XXXX` days continue rendering cleanly.
