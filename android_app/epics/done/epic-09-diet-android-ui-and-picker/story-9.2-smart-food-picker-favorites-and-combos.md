# Story 9.2: 1-Tap Smart Food Picker (`★ Favorites`, Multipliers & Saved Combos)

**Epic:** [Epic 9 — Android `Logs → Diet` UI, Goal Modes & 1-Tap Smart Picker](./README.md)  
**Status:** `Completed`

## Scope
Implement the fast repeat-logging `Add Food` screen (`Smart` and `Combos` tabs) so previously logged items, weekly staples, favorites, and reusable meal combos can be logged in 1 tap offline (`ui_design.md` §2.4).

## Tasks
- [x] Build `FoodPickerViewModel` & `FoodPickerScreen` with meal-slot dropdown (`Breakfast`, `Lunch`, `Dinner`, `Snack`, `Pre-Workout`, `Post-Workout`) and instant offline search bar filtering personal `food_items` by name/brand.
- [x] Implement **`Smart` tab**:
  - Display personal `food_items` ranked by recency, frequency, and ~7-day / same-meal-window patterns with context badges (e.g., `7d ago · Lunch`, `Frequent`).
  - Add **`★ Favorites`** filter chip and per-item favorite star toggle.
  - Add live portion multiplier pills (`0.5×`, `1×`, `1.5×`, `2×`, plus custom `g`/`ml` input) that recalculate kcal and P/C/F before 1-tap `+ Add`.
- [x] Implement **`Combos` tab**:
  - List saved `meal_combos` with constituent items and total kcal/macros for 1-tap logging.
  - Add **Create / Edit Combo** sheet allowing users to group multiple `food_items` into a reusable combo (and "Save current meal as Combo" shortcut from Diet Today).
- [x] Write unit & Compose UI tests verifying search filtering, `★ Favorites` toggle, portion multiplier math, and combo expansion into `meal_entries`.

## Acceptance Criteria
- Logging a repeat item or saved combo takes ≤ 2 taps and works 100% offline.
- Multiplier adjustments accurately scale calories, protein, carbs, fat, and optional nutrients.

## Evidence & Artifacts
- [`artifacts/story-9.1-9.3-gradle-gate.log`](./artifacts/story-9.1-9.3-gradle-gate.log) — Full Gradle verification gate (`ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`) passing (`165/165` JVM & Robolectric tests green).
