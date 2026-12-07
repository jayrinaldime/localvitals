# Story 11.2: 24h Synchronized Timeline Meal Markers & Desktop Food Library

**Epic:** [Epic 11 — Web Dashboard `/diet`, 24h Meal Markers & `watch-health` Skill](./README.md)  
**Status:** `Completed`

## Scope
Overlay timestamped meal markers (`HH:MM · kcal`) onto the synchronized 24h intraday biometric timeline on `Overview` and `/diet`, and provide a desktop **Food Library & Combos Manager** to curate `food_items` and `meal_combos`.

## Tasks
- [ ] Extend the 24h synchronized ECharts timeline component with optional **Meal Marker pins** (`markLine` / `markPoint` at `logged_ts_utc` showing `HH:MM · kcal`, with hover tooltip detailing meal type, carbs/protein/fat, and items) aligned with Heart Rate, Sleep, Steps, and future CGM/BGM Blood Glucose series.
- [ ] Add a toggle pill (`Show Meals`) in the 24h timeline header (persisted in UI preferences).
- [ ] Build the desktop **Food Library & Saved Combos** panel on `/diet`:
  - Searchable, filterable (`All` | `★ Favorites` | `Barcode` | `OCR` | `Vision AI` | `Manual`) table of `food_items` with inline edit, favorite toggle, and soft-delete.
  - Reusable **Saved Combos** editor for creating/updating multi-item meals synced down to Android.
- [ ] Add Vitest tests for meal marker alignment and food library CRUD state.

## Acceptance Criteria
- Hovering a meal marker on the 24h timeline synchronizes the vertical crosshair across all intraday biometric charts.
- Edits to `food_items` or `meal_combos` on desktop sync cleanly to `android_app/` on next pull.

## Evidence & Artifacts
- [`artifacts/story-11.1-11.2-frontend-checks.txt`](./artifacts/story-11.1-11.2-frontend-checks.txt) — Biome, `tsc --noEmit`, `html-validate`, and Vitest (`dietCharts.test.ts` + `10/10` total tests passing).
