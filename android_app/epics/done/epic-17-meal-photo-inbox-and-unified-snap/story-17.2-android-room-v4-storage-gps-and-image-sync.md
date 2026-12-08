# Story 17.2: Android Room `v4`, Local Photo Storage, GPS Importer & Foreground Image Sync

**Epic:** [Epic 17 — Unified Snap / Scan & Meal Photo Inbox](./README.md)  
**Roadmap Spec:** [`roadmap/android_meal_photo_inbox.md`](../../../roadmap/android_meal_photo_inbox.md)  
**Status:** `Completed`

## Scope
Upgrade Android Room to `v4` with `PendingMealPhotoEntity`, add private sandbox JPEG storage (`filesDir/meal_photos/`), implement `MealPhotoImporter` (EXIF timestamp/GPS extraction, in-app GPS capture, auto meal-slot inference, and `mealGroupUuid` batching), and wire foreground JPEG upload into `SyncCoordinator` / `DietSyncHandler`.

## Implementation Plan & Tasks

1. **Room `v4` Schema & DAOs (`DietEntities.kt`, `WatchDatabase.kt`, `DietDao.kt`, `UserMigrationDao.kt`, `DashboardDao.kt`):**
   - Add `PendingMealPhotoEntity` (`user_id`, `client_uuid`, `meal_group_uuid`, `local_date`, `captured_ts_utc`, `meal_type`, `notes`, `location_label`, `latitude`, `longitude`, `status`, `meal_entry_client_uuid`, `has_image`, `image_synced`, `created_utc`, `updated_utc`, `deleted_utc`, `sync_state`).
   - Bump `WatchDatabase` to `version = 4`, add `MIGRATION_3_4`, and verify exported schema `4.json`.
   - Add `DietDao` queries: `observePendingMealPhotosForDate`, `observeLoggedMealPhotosForDate`, `getPendingMealPhotoPush`, `getUnuploadedMealPhotos`, `markPendingMealPhotosSynced`, `markPendingMealPhotoImageSynced`, `updatePendingGroupSlot`, `updatePendingGroupTime`, `softDeletePendingMealPhoto`.
   - Add `pending_meal_photos` to `UserMigrationDao.remapLocalUserId` and `DashboardDao.getPendingCount`.

2. **Private Sandbox Storage (`data/diet/MealPhotoStorage.kt`):**
   - Save compressed EXIF-stripped JPEGs (`<= 1024px`, quality 85) under `context.filesDir/meal_photos/<clientUuid>.jpg` (never `cacheDir` or SQLite BLOBs).
   - Provide `fileFor(clientUuid)`, `saveBitmap(...)`, and `delete(clientUuid)`.

3. **Importer & GPS Location (`data/diet/MealPhotoImporter.kt`, `AppContainer.kt`):**
   - Read EXIF `DateTimeOriginal` (or `TAG_DATETIME`) and EXIF GPS via `android.media.ExifInterface` before compressing/stripping EXIF on imported/shared URIs.
   - Capture current device GPS (`LocationManager` last-known / current location when `ACCESS_FINE_LOCATION` or `ACCESS_COARSE_LOCATION` is granted; null if unavailable) on in-app snaps.
   - Implement pure-Kotlin `inferMealSlotForEpochSeconds(epochSeconds, zoneId)` (`04:00–10:29` Breakfast, `10:30–14:59` Lunch, `15:00–17:29` Snack, `17:30–22:29` Dinner, else Snack).
   - Support shared `mealGroupUuid` across all photos in a batch/session.
   - Wire `mealPhotoStorage` and `mealPhotoImporter` in `AppContainer`.

4. **Bidirectional Metadata + JPEG Upload Sync (`MobileSyncDtos.kt`, `WatchApiService.kt`, `DietSyncMappers.kt`, `ConflictMerger.kt`, `DietSyncHandler.kt`, `SyncCoordinator.kt`, `AvatarSyncHelper.kt`):**
   - Add `MobilePendingMealPhotoDto` to push/pull DTOs, mappers, and LWW `ConflictMerger.mergePendingMealPhoto` (deleting local JPEG file when a remote `deletedUtc != null` tombstone arrives).
   - Add `POST api/v1/diet/pending-photos/{clientUuid}/image` to `WatchApiService`.
   - Upload unuploaded local JPEGs in `DietSyncHandler.uploadPendingMealPhotoImages` right after `mobile/push`.
   - Extract `AvatarSyncHelper.kt` from `SyncCoordinator.kt` to keep `SyncCoordinator` below Detekt's `LargeClass` threshold.

5. **Tests & Verification:**
   - Add JVM unit tests for `MealPhotoImporter` (EXIF parsing + slot inference), `ConflictMerger.mergePendingMealPhoto`, and `MIGRATION_3_4` / sync round-trip.
   - Run `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- [x] Room `v4` migrates cleanly from `v3` (`MIGRATION_3_4`) and exports `4.json`.
- [x] Photos are stored as `<= 1024px` EXIF-stripped JPEGs in `filesDir/meal_photos/` and uploaded reliably during foreground sync.
- [x] Remote delete tombstones clean up the local JPEG file on next pull.
- [x] Full Android verification gate passes.

## Evidence & Artifacts
- [story-17.2-android-room-v4-sync.md](./artifacts/story-17.2-android-room-v4-sync.md)
