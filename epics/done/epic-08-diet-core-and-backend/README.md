# Epic 8: Diet Core Schema, Sync API & Android Offline Data Layer

**Status:** `Completed` (Automated CI/Unit Gate green; On-Device APK Testing pending user verification)

## Goal
Build the shared SQLAlchemy 2.x diet schema, goal-aware nutrition analytics (including Weekly Adaptive TDEE and smart repeat-item ranking), REST & mobile bidirectional sync endpoints (`core/` + `web_dashboard/`), and matching Android Room entities/DAOs + `SyncCoordinator` wiring (`android_app/`).

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 8.1](./story-8.1-core-diet-orm-and-analytics.md) | Core Diet ORM Schema, Goal Budgets & Adaptive TDEE (`core/`) | `[x]` Completed |
| [Story 8.2](./story-8.2-diet-rest-api-and-mobile-sync.md) | Diet REST API, Mobile Bidirectional Sync & Lookup Proxy (`web_dashboard/`) | `[x]` Completed |
| [Story 8.3](./story-8.3-android-room-diet-entities-and-sync.md) | Android Room Diet Entities, DAOs & `SyncCoordinator` Wiring (`android_app/`) | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)
- [x] **Backend (`core/` + `web_dashboard/`):** `uv run pytest`, `uv run ruff check`, `uv run black --check`, and `uv run mypy` pass covering ORM creation, all 5 `goal_type` alert polarities, Adaptive TDEE math, smart ranking, and mobile push/pull round-trips.
- [x] **Android (`android_app/`):** `./gradlew ktlintCheck detekt testDebugUnitTest` passes covering Room migration/DAO CRUD, `clientUuid` / `deletedUtc` tombstones, `NutritionGoalCalculator`, and `MockWebServer` sync round-trips.

## User Acceptance Criteria (On-Device APK Testing)
- [ ] Upgrading an existing app install migrates Room cleanly without losing existing `daily_notes`, `body_weight_logs`, or watch telemetry.
- [ ] Syncing against the updated home server pulls/pushes diet records cleanly with zero schema errors.
