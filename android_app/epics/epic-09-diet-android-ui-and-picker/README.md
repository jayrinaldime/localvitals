# Epic 9: Android `Logs → Diet` UI, Goal Modes & 1-Tap Smart Picker

**Status:** `Completed`

## Goal
Deliver the complete offline-first Diet UI inside the Android `Logs` tab (`[ Diet | Notes | Body ]` Material 3 segmented toggle, preserving Daily Notes & Body untouched), including the goal-aware calorie/macro ring, Daily Goal Summary card, hydration quick-add, 1-tap Copy Yesterday, and the 4-tab Smart Food Picker (`Smart` + `★ Favorites`, `Combos`, `AI Text`, `Manual`) per [`docs/diet_and_calorie_tracking/ui_design.md`](../../../docs/diet_and_calorie_tracking/ui_design.md).

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 9.1](./story-9.1-logs-segmented-toggle-and-diet-today.md) | `Logs` Segmented Toggle (`Diet \| Notes \| Body`) & Diet Today UI | `[x]` Completed |
| [Story 9.2](./story-9.2-smart-food-picker-favorites-and-combos.md) | 1-Tap Smart Food Picker (`★ Favorites`, Multipliers & Saved Combos) | `[x]` Completed |
| [Story 9.3](./story-9.3-manual-entry-ai-text-and-goal-settings.md) | Manual Entry, AI Plain-Text Estimator & Goal Mode Settings Sheet | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)
- [x] `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug` passes.
- [x] Robolectric Compose UI tests verify `[ Diet | Notes | Body ]` switching preserves unsaved Daily Notes drafts, goal-aware ring polarity switches cleanly across `fat_loss` vs. `lean_bulk`, 1-tap Copy Yesterday populates meals, and `+250ml` water updates totals immediately.

## User Acceptance Criteria (On-Device APK Testing)
- [ ] Open `Logs` on Android 15–17 → switch between `Diet`, `Notes`, and `Body` with the pinned `< Date >` header → confirm existing Daily Notes (sleep bedtime/wake time & notes) and Body work identically.
- [ ] Turn on **Airplane Mode** → log meals via 1-Tap Smart Picker, Saved Combos, Manual Entry, and Copy Yesterday → toggle `0%` vs `50%` eat-back and `Fat Loss` vs `Lean Bulk` → force-close & reopen offline → confirm full persistence and clean sync when reconnected.
