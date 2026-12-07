# Story 15.1: Web `/workouts` Page: Session History, Per-Machine PRs & Weekly Muscle/Sub-Muscle Volume Charts

**Epic:** [Epic 15 — Web Dashboard `/workouts`, 24h Overlays & `watch-health` AI Planner](./README.md)  
**Status:** `Completed`

## Scope
Build the `/workouts` page in `web_dashboard/frontend/` with session history, per-session checklist/set/HR detail drawer, per-exercise PR & progression ECharts, and weekly working-set volume charts grouped by `muscle_group` / `target_muscle`.

## Tasks
- [x] Add `/workouts` route and navigation item in `web_dashboard/frontend/src/AppShell.tsx` + TanStack Query hooks wired to `/api/v1/workouts/*` and active-tab auto-refresh (`D-016`).
- [x] Build **Session History & Detail View:**
  - Filterable list of Cardio, Strength, and Mixed sessions showing date, duration, calories (`watch`/`machine`/`manual`), avg/max HR, and checklist completion ratio.
  - Session detail drawer displaying ECharts HR + HR-zone curve (`workout_hr_samples`), per-item execution timeline, and per-set table (`weight`, `reps` or `duration_sec`, `set_type`, volume).
- [x] Build **Per-Exercise PR & Progression Charts:**
  - Exercise/machine selector displaying PR badges (**Max Weight**, **Max Reps at Weight**, **Estimated Epley 1RM**), ECharts progression curves, and unit-aware (`metric`/`imperial`) labels.
- [x] Build **Weekly Muscle & Sub-Muscle Volume Chart:**
  - ECharts stacked/grouped bar chart powered by `GET /api/v1/workouts/volume/weekly?weeks=8` showing weekly completed working sets & tonnage per `muscle_group` and optional `target_muscle` (e.g., `biceps`, `triceps`, `upper_chest`, `quads`).
- [x] Verify Biome, `tsc --noEmit`, `html-validate`, and Vitest pass.

## Acceptance Criteria
- Synced mobile sessions render full per-set history, PRs, HR traces, and weekly muscle working sets on `/workouts` in both Dark and Light themes.

## Evidence & Artifacts
- [`artifacts/story-15.1-15.2-frontend-checks.txt`](./artifacts/story-15.1-15.2-frontend-checks.txt) — `tsc --noEmit`, Biome, `html-validate`, Vitest (`15/15`), and Vite production build passing.
