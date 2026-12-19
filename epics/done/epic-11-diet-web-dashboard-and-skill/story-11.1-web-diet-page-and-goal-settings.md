# Story 11.1: Web `/diet` Page, Goal Mode Settings & Calorie Balance Charts

**Epic:** [Epic 11 — Web Dashboard `/diet`, 24h Meal Markers & `watch-health` Skill](./README.md)  
**Status:** `Completed`

## Scope
Build the `/diet` SPA route in `web_dashboard/frontend/` matching [`docs/diet_and_calorie_tracking/ui_design.md`](../../../docs/diet_and_calorie_tracking/ui_design.md) §3 with `Today` | `7D` | `30D` | `90D` timeframe switching, goal-aware KPI cards, ECharts calorie balance & macro trend visualizations, and a Goal Mode settings drawer.

## Tasks
- [ ] Add `Diet` (`/diet`) route to `AppShell` navigation bar (`Overview · Trends · Diet · Body · Notes · Device`) with `Today | 7D | 30D | 90D` timeframe pills and date stepper.
- [ ] Build **Daily Goal Summary KPI Strip**:
  - Today Intake vs. Target (with goal-type badge & goal-aware alert color), Protein & Micros (Fiber/Sugar/Sodium/Water), Weekly Adaptive TDEE (with target rate & target BF%), and 7D Calorie Balance / Weight Trend.
- [ ] Build ECharts **Calorie Intake vs. Target & Watch Burn** chart (grouped intake vs. watch TDEE burn bars, dashed fixed-budget reference line, goal-polarity bar coloring, hover tooltips) and **Macro Split Trend** chart across `7D` / `30D` / `90D`.
- [ ] Build **Goal Settings Popover/Drawer** (`goal_type`, `target_rate_kg_per_week`, `target_body_fat_pct`, `target_kcal`, `target_protein_g`, `workout_eatback_pct` `0%`/`50%`) and **Today's Meal Log Table** with inline Add / Edit / Delete and `Copy Yesterday`.
- [ ] Respect active-tab auto-refresh (`D-016`) with draft protection so unsaved edits are never overwritten.
- [ ] Add Vitest unit tests and verify Biome + `tsc --noEmit` + `html-validate`.

## Acceptance Criteria
- `/diet` renders cleanly in both Dark and Light modes with tabular numerals and `< 100 ms` view switches.
- Goal mode changes immediately update bar polarity and KPI labels and persist via `/api/v1/diet/goals`.

## Evidence & Artifacts
- [`artifacts/story-11.1-11.2-frontend-checks.txt`](./artifacts/story-11.1-11.2-frontend-checks.txt) — Biome, `tsc --noEmit`, `html-validate`, and Vitest (`10/10` tests passing).
