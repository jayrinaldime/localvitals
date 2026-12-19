# Epic 12: Workout Core Schema, `0x77`/`0x78` BLE Protocol & Offline Data Layer

**Status:** `Completed`

## Goal
Verify `HK13_XXXX` app-controlled workout mode (`0x77` / `0x78`) on hardware, port its pure-Kotlin BLE codec, build the shared 8-table SQLAlchemy 2.x workout schema + PR/volume/calorie analytics (`core/`), expose REST & mobile bidirectional sync endpoints (`web_dashboard/`), and add matching Android Room entities/DAOs + `SyncCoordinator` wiring (`android_app/`).

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 12.1](./story-12.1-ble-0x77-0x78-verification-and-protocol.md) | `HK13_XXXX` Live `0x77`/`0x78` Hardware Verification & Pure-Kotlin BLE Protocol (`core/` + `android_app/ble/`) | `[x]` Completed |
| [Story 12.2](./story-12.2-core-workout-orm-analytics-and-seed.md) | Core 8-Table Workout ORM, PR/Volume Analytics, Calorie Reconciliation & Beginner Seed Catalog (`core/`) | `[x]` Completed |
| [Story 12.3](./story-12.3-workout-rest-api-mobile-sync-and-room.md) | Workout REST API, Mobile Bidirectional Sync & Android Room Entities/DAOs (`web_dashboard/` + `android_app/`) | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)
- [x] **Backend (`core/` + `web_dashboard/`):** `uv run pytest`, `uv run ruff check`, `uv run black --check`, and `uv run mypy` pass covering all 8 ORM tables, `ON DELETE SET NULL` plan deletion preservation, Epley 1RM / PRs, weekly working sets per `muscle_group`/`target_muscle`, calorie reconciliation, beginner catalog seeding, and ordered UUID→FK mobile push/pull round-trips.
- [x] **Android (`android_app/`):** `./gradlew ktlintCheck detekt testDebugUnitTest` passes covering `0x77`/`0x78` golden hex vectors (big-endian `u16`/`u24`), `FakeWatchSimulator` live workout stream, Room migration + 8 DAOs (`clientUuid` / `deletedUtc` tombstones, 5s HR sample dedup), and `MockWebServer` sync round-trips.

## User Acceptance Criteria (On-Device APK Testing)
- [ ] Phase 0 hardware test confirms `HK13_XXXX` responds to `0x77 [1, 7]` (Running) and `0x77 [1, 10]` (Workout) with continuous `0x78` live HR/steps/distance/kcal packets and stops cleanly on `0x77 [4, sportType]`.
- [x] Upgrading an existing app install migrates Room cleanly without losing existing `daily_notes`, `body_weight_logs`, diet records, or watch telemetry.
- [ ] Syncing against the updated home server pulls/pushes workout catalog, plans, schedules, and sessions with zero schema errors.
