# Story 17.4 Verification Evidence

- Added `PendingMealGroup` & `photosByEntryUuid` state + `updatePendingGroupSlot`, `updatePendingGroupTime`, `discardMealPhoto`, `photoFileFor` to `DietTodayViewModel`.
- Rendered in-slot `PendingMealGroupRow` (thumbnail, `+N`, `Pending` badge, `HH:mm`, GPS `Map` pin) and logged meal thumbnails inside `MealSlotCard` (`DietTodayContent.kt`).
- Added `PendingMealDetailSheet` and `LoggedMealDetailSheet` (`MealPhotoDialogs.kt`) with multi-angle photo gallery, per-photo `Discard Photo`, editable slot/time, Google Maps `geo:` intent, and full macro breakdown.
- `ktlintCheck`, `detekt`, `testDebugUnitTest` (213 tests, including `DietAndLogsUiTest`), `lintDebug`, and `assembleDebug`: **All Passed**.
