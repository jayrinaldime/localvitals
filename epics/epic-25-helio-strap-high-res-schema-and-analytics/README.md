# Epic 25: Amazfit Helio Strap — High-Resolution Schema, Auto-Workouts &amp; Analytics (Milestone 2)

**Status:** `Completed`

## Goal
Unlock the Amazfit Helio Strap's full high-resolution biometric fidelity and new health domains in `core/` and `skills/health-coach/` via **strictly additive ORM tables**—preserving `1s`/`1m` heart rate, `1m` activity/wear/stress/skin temperature, `5m` SpO2, overnight respiratory rate &amp; OSA, daily RHR/PAI/BioCharge/AFib, and auto-detected strap workouts—while keeping `HK13_XXXX` data and queries 100% compatible.

> **Roadmap Spec:** [`roadmap/ble_amazfit_helio_strap.md`](../../roadmap/ble_amazfit_helio_strap.md)  
> **Depends On:** [Epic 24](../epic-24-helio-strap-core-driver-and-sync-server/README.md)  
> **Scope:** `core/` · `skills/health-coach/`

---

## Story Dependency Flow

```mermaid
flowchart LR
    S1["Story 25.1<br/>Additive High-Res &amp;<br/>New-Biometric ORM Tables"] --> S2["Story 25.2<br/>Full-Stream Ingest &amp;<br/>Auto-Workout Import"]
    S2 --> S3["Story 25.3<br/>Adaptive 1m/5m Queries<br/>&amp; Health Coach Report"]
```

## Stories

| Story | Scope | Title | Status |
| --- | --- | --- | --- |
| [Story 25.1](./story-25.1-high-res-and-new-biometric-orm-tables.md) | `core/` | Additive High-Resolution &amp; New-Biometric ORM Tables (`heart_rate_1m`, `heart_rate_1s_blocks`, `skin_temperature_1m`, `daily_readiness_metrics`, `device_alarms`, etc.) | `[x]` Completed |
| [Story 25.2](./story-25.2-helio-full-stream-ingest-and-auto-workouts.md) | `core/` | Full-Stream Helio Strap Ingestion (`0x55`/`0x57`, `0x2E`, `0x38`, `0x26`/`0x4A`, `0x0D`, `0x11`, Mod `73`) &amp; Auto-Workout Import (`0x05`/`0x06`/`0x3B`/`0x46`) | `[x]` Completed |
| [Story 25.3](./story-25.3-adaptive-resolution-queries-and-health-coach.md) | `core/`, `skills/health-coach/` | Adaptive 1-Min / 5-Min Intraday Queries, Skin Temp Baseline Deviation &amp; `health-coach` Enrichment | `[x]` Completed |

---

## Automated Verification Gate
- `uv run pytest core/ web_dashboard/ && uv run ruff check core/ skills/ && uv run black --check core/ skills/ && uv run mypy core/`
