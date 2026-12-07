# Story 12.3: Workout REST API, Mobile Bidirectional Sync & Android Room Entities/DAOs (`web_dashboard/` + `android_app/`)

**Epic:** [Epic 12 — Workout Core Schema, `0x77`/`0x78` BLE Protocol & Offline Data Layer](./README.md)  
**Status:** `Completed`

## Scope
Extend `core/src/core/sync/mobile.py` and `web_dashboard/` with workout bidirectional mobile sync + `/api/v1/workouts/*` REST endpoints, and add all 8 matching Android Room entities, DAOs, schema migration, and `SyncCoordinator` wiring in `android_app/`.

## Tasks
- [ ] Extend `POST /api/v1/sync/mobile/push` and `GET /api/v1/sync/mobile/pull` in `core/src/core/sync/mobile.py` & `web_dashboard/backend/src/web_dashboard/routers/mobile_sync.py` in strict dependency order (`workout_exercises` → `workout_plans` → `workout_plan_items` → `workout_schedule` → `workout_sessions` → `workout_session_items` → `workout_sets` → batched `workout_hr_samples` with idempotent `ON CONFLICT DO NOTHING`).
- [ ] Add `/api/v1/workouts/*` FastAPI router (`sessions`, `sessions/{id}`, `exercises` CRUD + `/history`, `volume/weekly`, `plans` CRUD, `schedule` CRUD, and `exercises/seed-starter`) with Pydantic v2 validation (including `https://` scheme validation for `demo_video_url`).
- [ ] Add 8 Room `@Entity` classes in `android_app/` (keyed by `(user_id, client_uuid)` with local `sync_state`, plus `user_id` on `WorkoutHrSampleEntity` for multi-user retention pruning), `WorkoutDao`, `WatchDatabase` schema migration (exporting schema JSON), `UserMigrationDao.remapLocalUserId` support, and `RetentionPruner` coverage (never pruning `PENDING_PUSH` rows).
- [ ] Wire workout push/pull into `WatchApiService`, `ConflictMerger`, and `SyncCoordinator` (foreground-only per `AD-005`).
- [ ] Write backend `pytest` + `httpx` tests and Android Room migration + `MockWebServer` bidirectional sync tests.

## Acceptance Criteria
- Offline workouts created on Android (exercises, plans, schedule, active session checklist, sets, and 5s HR samples) push cleanly and resolve UUID→FK on the server; desktop web edits pull cleanly to Android.
- `./gradlew ktlintCheck detekt testDebugUnitTest` and backend `pytest`/`ruff`/`black`/`mypy` all pass.

## Evidence & Artifacts
- [`story-12.3-backend-gate.txt`](./artifacts/story-12.3-backend-gate.txt) (`uv run pytest` 97/97 passing including `web_dashboard/backend/tests/test_workouts_and_sync.py`)
- [`story-12.3-android-gate.txt`](./artifacts/story-12.3-android-gate.txt) (`./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` green; 186/186 tests passing including `WorkoutDaoAndMigrationTest` & `SyncCoordinatorWorkoutTest`)
- [`3.json`](../../../app/schemas/com.watchcompanion.app.data.local.WatchDatabase/3.json) (exported Room v3 schema)
