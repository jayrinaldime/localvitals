# Story 26.2: 1-Min Intraday Zoom, Skin Temp, Readiness &amp; Auto-Workout UI

**Status:** `[ ]` Todo  
**Scope:** `web_dashboard/`

## Goal
Surface the Helio Strap's higher-resolution telemetry and new biometric domains across the Web Dashboard's Today timeline, Trends, and Workouts pages with full Dark/Light theme parity.

## Implementation Tasks
1. **Backend Endpoints (`web_dashboard/backend/src/web_dashboard/routers/dashboard.py` &amp; `trends.py`):**
   - Return adaptive 1-min intraday series (with `resolution: "1m" | "5m"` metadata and `min`/`max` HR bounds), `skin_temperature_1m`, `sleep_respiratory_rate`, and `daily_readiness` (RHR, PAI, BioCharge, OSA, overnight RMSSD/SDNN, skin temp delta) on `GET /api/v1/today`.
   - Expose `GET /api/v1/intraday/hr-1s?start_ts=...&amp;end_ts=...` for on-demand 1 Hz zoom inspection.
2. **Frontend Visualizations (`web_dashboard/frontend/src/`):**
   - Upgrade `IntradayStack.tsx` to render 1-min HR with subtle `min–max` envelope shading, 1-min Stress, 5-min SpO2 markers, and conditional **Skin Temperature (°C + delta)** &amp; **Overnight Respiratory Rate** tracks when data exists.
   - Add **PAI**, **BioCharge / Readiness**, and **Skin Temp Delta** KPI chips to Today's summary strip (hidden automatically on `HK13`-only profiles/dates).
   - Render auto-detected strap workout badges, Aerobic/Anaerobic Training Effect, and Recovery HR in `/workouts` `SessionDetailDrawer.tsx`.

## Automated Unit Test &amp; Lint Criteria
- Backend API tests for `1m` vs `5m` fallback payloads and `hr-1s` window unpacking.
- Frontend Vitest + `tsc --noEmit` + Biome + `html-validate` + Vite build green.

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-26-helio-strap-web-dashboard/artifacts/`.)*
