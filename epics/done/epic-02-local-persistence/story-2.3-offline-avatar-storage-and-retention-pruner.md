# Story 2.3: Offline WebP Avatar Storage & RetentionPruner

**Epic:** [Epic 2 — Local Persistence, Preferences & Offline Data Layer](./README.md)  
**Status:** `Completed`

## Scope
Implement offline-first `256×256` EXIF-stripped WebP profile avatar storage under `context.filesDir/avatars/` (integrating with Coil 3 and Android's permissionless Photo Picker) and implement `RetentionPruner` to prune old `SYNCED` intraday telemetry beyond the user's configured retention window while strictly protecting `PENDING_PUSH` rows.

## Tasks
- [x] Implement `AvatarStorage` (`data/local/AvatarStorage.kt`):
  - Store avatars at `context.filesDir/avatars/user_<id>.webp` (never in `cacheDir`, never as SQLite BLOBs).
  - Decode picked `Uri` via `ImageDecoder` (API 35+), center-crop & scale to `256×256`, and compress with `Bitmap.CompressFormat.WEBP_LOSSY` (EXIF stripped automatically).
  - Support saving downloaded server WebP bytes, deleting local avatar files, renaming local avatar files (`renameAvatar(fromUserId, toUserId)` for offline `-1L` → server profile migration), and returning `File?` for Coil 3 rendering.
- [x] Configure Coil 3 (`ImageLoader`) to load local avatar files offline cleanly with initials fallback when absent.
- [x] Implement `RetentionPruner` (`data/sync/RetentionPruner.kt`) with injectable `Clock`:
  - Compute cutoff `localDate = today - retentionDays` (`30 | 90 | 180 | 365 | 730 | 1095`).
  - Delete `SYNCED` intraday telemetry rows older than cutoff (`heart_rate_5m`, `activity_15m`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `sleep_sessions`, `sleep_segments`, `point_measurements`, `battery_readings`, `energy_scores_5m`).
  - Guarantee rows with `syncState = 'PENDING_PUSH'` are **never** pruned regardless of age.
  - Provide `getLocalDatabaseSizeBytes(): Long` helper for `Settings → Offline Storage`.
- [x] Write JUnit 5 + Robolectric unit tests verifying:
  - `RetentionPruner` deletes old `SYNCED` rows beyond `retentionDays` while preserving rows within the window and preserving all `PENDING_PUSH` rows older than the cutoff.
  - `AvatarStorage` writes, reads, and deletes files cleanly under the avatars directory.

## Acceptance Criteria
- `RetentionPruner` passes deterministic `Clock`-based tests across all 6 retention windows (`1M`–`3Y`).
- Zero storage permissions are requested for avatar picking or storage.

## Evidence & Artifacts
- `AvatarStorageTest` Robolectric report (2/2 passed): [`story-2.3-avatar-storage-tests.xml`](./artifacts/story-2.3-avatar-storage-tests.xml)
- `RetentionPrunerTest` Robolectric report (2/2 passed across all 6 retention windows `30..1095` days): [`story-2.3-retention-pruner-tests.xml`](./artifacts/story-2.3-retention-pruner-tests.xml)
- Full Docker Gradle verification gate: [`story-2.1-docker-gradle-gate.txt`](./artifacts/story-2.1-docker-gradle-gate.txt)
