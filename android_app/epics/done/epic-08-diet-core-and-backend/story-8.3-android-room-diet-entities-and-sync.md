# Story 8.3: Android Room Diet Entities, DAOs & `SyncCoordinator` Wiring (`android_app/`)

**Epic:** [Epic 8 — Diet Core Schema, Sync API & Android Offline Data Layer](./README.md)  
**Status:** `Completed`

## Scope
Mirror all diet tables in Android Room with local `syncState` (`PENDING_PUSH` | `SYNCED`), add a pure Kotlin `NutritionGoalCalculator`, and wire bidirectional push/pull into `SyncCoordinator` and Retrofit DTOs.

## Tasks
- [x] Add Room entities (`FoodItemEntity`, `MealComboEntity`, `MealComboItemEntity`, `NutritionGoalEntity`, `MealEntryEntity`, `WaterLogEntity`) keyed by `(userId, clientUuid)` with `deletedUtc` and indexed `syncState`, plus safe Room schema migration.
- [x] Implement DAOs (`DietDao`) with reactive `Flow` queries for a day's meal entries, water total, smart-ranked `food_items` (recency + frequency + ~7d meal-window + `isFavorite`), saved combos, and pending-push queries.
- [x] Implement pure Kotlin `NutritionGoalCalculator` under `domain/` matching `core/` math:
  - Mifflin-St Jeor default budget, `workoutEatbackPct` (`0%` / `50%`) effective target, and goal-aware alert polarity across all 5 `goal_type` modes.
- [x] Extend `MobileSyncPushRequest` / `MobileSyncPullResponse` DTOs and `SyncCoordinator` to push dirty diet rows and merge pulled server rows (including optional `#alcohol` auto-tag on local `DailyNoteEntity`).
- [x] Write JUnit 5 + Room + `MockWebServer` tests covering Room migration, DAO smart ranking, `NutritionGoalCalculator`, and bidirectional sync round-trips.

## Acceptance Criteria
- All diet reads/writes work 100% offline in Room with zero server ID round-trips.
- Room migration preserves all existing user profiles, watch telemetry, daily notes, and body logs.

## Evidence & Artifacts
- [`artifacts/story-8.3-android-gradle-gate.log`](./artifacts/story-8.3-android-gradle-gate.log) — `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` green (`BUILD SUCCESSFUL`).
