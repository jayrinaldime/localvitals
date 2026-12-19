# Story 1.5: Web Settings → Smart Scales, `/body` Range Stats, Android Viewer & `watch-health` Skill

**Epic:** [Epic 1 — Bluetooth Smart Scale Integration](./README.md)  
**Phase:** Phase 5  
**Status:** `Completed`

## Scope
Deliver the full user-facing experience across Web (`web_dashboard/`), Android (`android_app/`), and the `watch-health` skill (`skills/watch-health/`): **Settings → Smart Scales** onboarding/pairing/policy UI, `/body` composition & segmental cards with range-aware comparisons (`1D`/`30D`/`90D`/`1Y` deltas + Min/Max/Mean/Median) and Weight+BMI-only manual entry, full `birth_date` + height profile sync, Android mobile-pull scale viewer & detail bottom sheet, and `watch-health` skill troubleshooting/sync/profile commands.

## Tasks
- [x] **Web Backend (`web_dashboard/backend/`):**
  - Add `/api/v1/scales` endpoints (`GET`, `POST /scan`, `POST /pair`, `PATCH /{mac}/settings`, `PUT /{mac}/slots`, `POST /{mac}/sync`, `GET /{mac}/inspect`).
  - Extend `GET /api/v1/body/summary` and `GET /api/v1/health-report` with `range=1d|30d|90d|1y|all` (and custom `start`/`end`), `composition`, `derived`, `period_deltas`, and `weight_stats` (`min`, `max`, `mean`, `median`).
  - Restrict manual `POST/PATCH /api/v1/body/weight` to Weight + optional BMI + Notes (ignoring/rejecting manual composition fields).
  - Add `birth_date` support to User Profile endpoints and keep `users.height_cm` synced when height logs are created/updated.
  - Extend `GET /api/v1/sync/mobile/pull` with additive nullable `bmi`, `source_device_mac`, `scale_slot_index`, and nested `composition` fields.
- [x] **Web Frontend (`web_dashboard/frontend/`):**
  - Add **Settings → Smart Scales** section (`+ Add Smart Scale` 3-step wizard, Battery `%` badge, sequential **Sync Scale Now**, **Re-pair**, **Diagnostics**, Battery-Saving Sync Policy controls, and Slots `1–4` mapping table).
  - Upgrade User Profile modal with full **Birthday (`birth_date`)** input.
  - Enhance `BodyPage.tsx` with `1D`/`30D`/`90D`/`1Y`/`All` range selector, Period Weight Statistics card (`Min`/`Max`/`Mean`/`Median`), whole-body composition cards + expandable 9 derived metrics, 3-zone segmental bars, source-labeled history table, and Weight+BMI-only manual entry modal.
- [x] **Android App (`android_app/`):**
  - Extend Room `BodyWeightEntity` + mobile pull DTOs (additive migration) to store synced scale `bmi` and composition fields, and carry `birth_date` in `ProfileEntities.kt`.
  - Update `BodyLogsContent.kt` and `BodyEntrySheets.kt`: remove Body Fat % from manual entry sheet (Weight + BMI + Notes only), add `1D`/`30D`/`90D`/`1Y` range comparisons + compact `Min/Max/Mean/Median` strip, render Body Composition `WatchCard` for `ble_scale` entries, and add tappable **Segmental & 9 Derived** `ModalBottomSheet`.
- [x] **`watch-health` Skill (`skills/watch-health/`):**
  - Add `watch_api.py` subcommands and `SKILL.md` workflows for retrieving scale measurements & battery, triggering scale sync, creating/updating user profiles (`birth_date`, `sex`, `height_cm`) & slot mappings, and running scale pair/re-pair/inspect troubleshooting.
- [x] Add backend API tests, frontend build verification, and Android unit/Compose UI tests. *(Backend, Vite build, and Android `./gradlew testDebugUnitTest assembleDebug` all passed.)*

## Acceptance Criteria
- Web `Settings → Smart Scales` can scan, pair, map slots, configure rate limits, and trigger manual syncs.
- Both Web `/body` and Android `BodyLogsContent` show `1D` vs. previous day deltas, `30D`/`90D`/`1Y` period deltas + `Min`/`Max`/`Mean`/`Median` stats, full scale composition/segmental views, and Weight+BMI-only manual entry.
- `uv run pytest web_dashboard/`, `npm run build` in `web_dashboard/frontend/`, and Android Gradle unit/lint checks pass.

## Evidence & Artifacts
- [`story-1.5-tests.txt`](./artifacts/story-1.5-tests.txt) — `uv run pytest web_dashboard/backend/tests/{test_scales_api,test_body_metrics_api,test_mobile_sync}.py` (`9 passed`), `npm run build` (`tsc --noEmit && vite build`), `watch_api.py scale --help`, and Android `./gradlew testDebugUnitTest assembleDebug` (`BUILD SUCCESSFUL`).
