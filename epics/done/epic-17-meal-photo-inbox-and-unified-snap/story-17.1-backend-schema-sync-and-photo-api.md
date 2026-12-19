# Story 17.1: Backend `PendingMealPhoto` Schema, Mobile Sync & Photo REST API

**Epic:** [Epic 17 — Unified Snap / Scan & Meal Photo Inbox](./README.md)  
**Roadmap Spec:** [`roadmap/android_meal_photo_inbox.md`](../../../roadmap/android_meal_photo_inbox.md)  
**Status:** `Completed`

## Scope
Add the `pending_meal_photos` ORM model (supporting multi-angle `meal_group_uuid` and GPS coordinates), wire bidirectional mobile sync in `core/`, expose attached photo UUIDs & GPS coordinates on `MealEntryDto`, and add `/api/v1/diet/pending-photos` REST endpoints with local JPEG disk storage in `web_dashboard/backend/`.

## Implementation Plan & Tasks

1. **ORM Model & Sync Version (`core/src/core/db/models.py`, `core/src/core/db/connection.py`):**
   - Add `PendingMealPhoto` (`pending_meal_photos`) with `photo_id`, `user_id` (FK `users.user_id` CASCADE), `client_uuid` (unique per user), `meal_group_uuid` (`String(36)`), `local_date`, `captured_ts_utc`, `meal_type`, `notes`, `location_label`, `latitude`, `longitude`, `status` (`pending | logged | dismissed`), `meal_entry_client_uuid`, `has_image`, `created_utc`, `updated_utc`, `deleted_utc`.
   - Register `"pending_meal_photos": PendingMealPhoto` in `EXPORTABLE_TABLES`.
   - Include `pending_meal_photos` `MAX(updated_utc)` in `get_sync_version_token()`.

2. **Bidirectional Mobile Sync (`core/src/core/sync/mobile.py`):**
   - Add `MobilePendingMealPhotoItem` (including `meal_group_uuid`, `latitude`, `longitude`, `status`, `meal_entry_client_uuid`, `has_image`, `deleted_utc`) to `MobileSyncPushRequest` and `MobileSyncPullResponse`.
   - Implement LWW push upsert (preserving `existing.has_image or incoming.has_image`) and date-bounded incremental pull.

3. **Diet Queries (`core/src/core/queries/diet.py`):**
   - Extend `MealEntryDto` with `photo_uuids: list[str]`, `latitude: float | None`, and `longitude: float | None`.
   - Populate `photo_uuids` and first available GPS coordinates from linked non-deleted `PendingMealPhoto` rows in `query_diet_day()`.

4. **Pending Photo Endpoints & Disk Storage (`web_dashboard/backend/src/web_dashboard/routers/diet.py`):**
   - Store JPEGs under `<data_dir>/meal_photos/<user_id>/<client_uuid>.jpg` (validating UUID against path traversal, size `<= 5 MiB`, JPEG magic bytes `\xff\xd8\xff`).
   - `GET /api/v1/diet/pending-photos` (`status=pending|logged|dismissed|all`): return chronological list including `meal_group_uuid`, `latitude`, `longitude`, and `maps_url` (`https://maps.google.com/?q=lat,lon`).
   - `POST /api/v1/diet/pending-photos/{client_uuid}/image`: accept raw `image/jpeg` or JSON `image_base64`, save file, set `has_image = True`.
   - `GET /api/v1/diet/pending-photos/{client_uuid}/image`: return `FileResponse(..., media_type="image/jpeg")`.
   - `POST /api/v1/diet/pending-photos/{client_uuid}/resolve`: accept nutrition fields + `extra_client_uuids: list[str]` (or `resolve_group: bool = True` to include all pending photos sharing the same `meal_group_uuid`), create 1 `MealEntry` (`source = "vision_ai"`) at original `captured_ts_utc`, link all photos via `meal_entry_client_uuid`, mark `status = "logged"`, and auto-tag `#alcohol` if `alcohol_kcal > 0`.
   - `POST /api/v1/diet/pending-photos/{client_uuid}/dismiss`: mark `status = "dismissed"`.
   - `DELETE /api/v1/diet/pending-photos/{client_uuid}`: soft-delete (`deleted_utc = now`, `has_image = False`) and delete the JPEG file from disk.

5. **Tests & Verification:**
   - Add pytest tests in `web_dashboard/backend/tests/test_diet_api.py` and `web_dashboard/backend/tests/test_mobile_sync.py`.
   - Run `uv run pytest`, `uv run black --check`, `uv run ruff check`, `uv run mypy`.

## Acceptance Criteria
- [x] `pending_meal_photos` auto-creates on existing `v2` SQLite/PostgreSQL databases via `ensure_schema_v2`.
- [x] Multi-angle photos sharing `meal_group_uuid` resolve cleanly into a single `MealEntry` with all `photo_uuids` and GPS coordinates exposed by `query_diet_day()`.
- [x] Deleting a photo soft-deletes the DB row, unlinks the JPEG file, and propagates via `mobile/pull`.
- [x] `uv run pytest`, `black`, `ruff`, and `mypy` pass.

## Evidence & Artifacts
- [story-17.1-backend-verification.md](./artifacts/story-17.1-backend-verification.md)
