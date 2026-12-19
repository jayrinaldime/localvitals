# Story 9.3: Manual Entry, AI Plain-Text Estimator & Goal Mode Settings Sheet

**Epic:** [Epic 9 — Android `Logs → Diet` UI, Goal Modes & 1-Tap Smart Picker](./README.md)  
**Status:** `Completed`

## Scope
Complete the `Add Food` screen (`Manual` and `AI Text` tabs) and add the `Nutrition Goals` configuration sheet so users can configure goal modes (`fat_loss`, `lean_bulk`, `recomp`, `maintenance`, `performance`), target rates, body-fat target, and calorie/macro budgets on-device.

## Tasks
- [x] Implement **`Manual` tab**:
  - Inputs for food name, serving label/grams, calories, optional P/C/F, expandable optional Fiber/Sugar/Sodium/Alcohol kcal, and **"Save to personal `food_items` for 1-tap reuse"** checkbox (checked by default).
  - Support quick one-off calorie entry without requiring macros.
- [x] Implement **`AI Text` tab**:
  - Plain-text meal description box (e.g., *"grilled salmon, 200g rice, miso soup"*) calling `POST /api/v1/diet/estimate-text`.
  - Render an editable itemized confirmation card (adjust servings/kcal/macros before saving); display a clear offline/unconfigured fallback message when offline or when no AI provider is configured.
- [x] Implement **`Nutrition Goals` bottom sheet** (accessible from the goal pill on `Diet Today`):
  - Select `goal_type` (`Fat Loss` | `Lean Bulk` | `Recomp` | `Maintenance` | `Performance`), `target_rate_kg_per_week`, optional `target_body_fat_pct`, daily `target_kcal` & `target_protein_g` (with "Auto-calculate from Profile" Mifflin-St Jeor button), `workout_eatback_pct` (`0%` / `50%`), `water_goal_ml`, and alcohol auto-tag toggle.
- [x] Write unit tests for manual validation, AI text response parsing/error handling, and goal persistence.

## Acceptance Criteria
- Manual entries auto-populate `food_items` when checked and appear immediately in Smart Add.
- Changing goal mode updates the `Diet Today` ring, alert polarity, and Daily Goal Summary immediately and syncs to the server.

## Evidence & Artifacts
- [`artifacts/story-9.1-9.3-gradle-gate.log`](./artifacts/story-9.1-9.3-gradle-gate.log) — Full Gradle verification gate (`ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`) passing (`165/165` JVM & Robolectric tests green).
