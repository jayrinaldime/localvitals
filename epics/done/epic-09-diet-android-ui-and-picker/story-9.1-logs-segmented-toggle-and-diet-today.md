# Story 9.1: `Logs` Segmented Toggle (`Diet | Notes | Body`) & Diet Today UI

**Epic:** [Epic 9 — Android `Logs → Diet` UI, Goal Modes & 1-Tap Smart Picker](./README.md)  
**Status:** `Completed`

## Scope
Upgrade the existing `Logs` screen segmented control from `[ Daily Notes | Body ]` to `[ Diet | Notes | Body ]` (leaving Daily Notes & Body untouched) and implement the `Diet Today` screen following [`docs/diet_and_calorie_tracking/ui_design.md`](../../../docs/diet_and_calorie_tracking/ui_design.md) §2.3.

## Tasks
- [x] Update `LogsScreen` segmented toggle to `[ Diet | Notes | Body ]` sharing the pinned `WatchDateHeader` (`< Date >`) and pull-to-refresh sync.
- [x] Build `DietTodayViewModel` & `DietTodayContent`:
  - **Calorie & Macro Hero Card:** Compose `Canvas` radial ring with tabular numerals (`tnum`), goal-type pill (`Fat Loss` / `Lean Bulk` / etc.), goal-aware alert text & ring color, `0% Fixed` / `50% Eat-Back` toggle chip, watch burn badge, Protein/Carbs/Fat progress bars, optional compact Fiber/Sugar/Sodium + BF Goal row, and alcohol auto-tag badge when present.
  - **Daily Goal Summary Card:** Cross-metric strip combining goal mode, 7D rolling weight trend, Adaptive TDEE, steps, and workout status.
  - **4 Quick-Log Action Chips:** `+ 1-Tap`, `Barcode`, `OCR`, `AI Text`.
  - **Hydration Bar:** Current water vs. goal with `+250ml` 1-tap button.
  - **Meal Cards (`Breakfast`, `Lunch`, `Post-Workout`, `Dinner`, plus `Pre-Workout` & `Snack` when populated):** Timestamp, kcal/protein summary, item list with source badges (`1-Tap`, `Combo`, `Barcode`, `OCR JP`, `Photo`, `AI Text`) and swipe/tap edit or delete, plus 1-tap **`Copy Yesterday`** button on empty meal slots.
- [x] Write ViewModel + Robolectric Compose UI tests covering all 5 goal polarities, Copy Yesterday, water increment, and untouched Daily Notes/Body tab switching.

## Acceptance Criteria
- Switching between `Diet`, `Notes`, and `Body` preserves `Daily Notes` sleep overrides and unsaved drafts.
- All calorie/macro/water updates appear instantaneously from Room (`PENDING_PUSH`) without network access.

## Evidence & Artifacts
- [`artifacts/story-9.1-9.3-gradle-gate.log`](./artifacts/story-9.1-9.3-gradle-gate.log) — Full Gradle verification gate (`ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`) passing (`165/165` JVM & Robolectric tests green).
