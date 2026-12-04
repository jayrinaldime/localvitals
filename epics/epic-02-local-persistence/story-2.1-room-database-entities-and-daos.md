# Story 2.1: Room Database, Entities, DAOs & Schema Tests

**Epic:** [Epic 2 — Local Persistence, Preferences & Offline Data Layer](./README.md)  
**Status:** `Completed`

## Scope
Create `WatchDatabase` (`exportSchema = true`, KSP compiler) with all `@Entity` classes and compile-time verified `@Dao` interfaces mirroring `core/src/core/db/models.py` (`v2+`), including `clientUuid`, `updatedUtc`, `deletedUtc`, `syncState`, natural composite keys for watch telemetry deduplication, and `room-testing` + Robolectric unit tests.

## Tasks
- [x] Define Room `@Entity` classes under `data/local/entity/`:
  - **Profiles & Devices:** `UserProfileEntity` (including `displayName`, `slug`, `timezone`, `unitSystem`, `birthYear`, `sex`, `heightCm`, `localAvatarPath`, `avatarUpdatedUtc`, `avatarSyncState`, `updatedUtc`, `profileSyncState` (`"SYNCED"` | `"PENDING_PUSH"`) for offline unit/profile edits; unlinked offline-only profiles use sentinel `userId = -1L`), `DeviceEntity` (including `lastServerWatchSyncUtc: Long?`), `DeviceAssignmentEntity` (including `syncState: String` so offline-paired watches register via `POST /api/v1/users/{id}/devices` on reconnect), `SyncCursorEntity` (keyed by `userId` so profile switching keeps independent `sinceUtc` / `lastServerSyncUtc` watermarks).
  - **User-Editable (Two-Way Sync):** `DailyNoteEntity` (keyed by `(userId, localDate)`, `actualSleepStart`, `actualSleepEnd`, `actualSleepQuality`, `napWindowsJson`, `tagsJson`, `notes`, `createdUtc`, `updatedUtc`, `deletedUtc`, `syncState`), `BodyWeightEntity` (`clientUuid`, `userId`, `localDate`, `measuredTsUtc`, `weightKg`, `bodyFatPct`, `source`, `notes`, `createdUtc`, `updatedUtc`, `deletedUtc`, `syncState`), `BodyHeightEntity` (`clientUuid`, `userId`, `localDate`, `measuredTsUtc`, `heightCm`, `source`, `notes`, `createdUtc`, `updatedUtc`, `deletedUtc`, `syncState`), `DesiredDeviceConfigEntity` (keyed by `(deviceMac, configKey)`, `configJson`, `appliedUtc`, `updatedUtc`, `deletedUtc`, `syncState`).
  - **Watch Telemetry & Rollups:** `HeartRate5mEntity`, `Activity15mEntity`, `DailyActivitySummaryEntity`, `Spo2HourlyEntity`, `Stress30mEntity`, `Hrv30mEntity`, `SleepSessionEntity` (with nullable/defaulted `protocolVersion` and `segmentsSha256` populated on BLE ingest/push), `SleepSegmentEntity`, `PointMeasurementEntity`, `BatteryReadingEntity`, `DeviceConfigEntity`, `EnergyScore5mEntity`, `DailyRollupEntity`. Every pushed telemetry table (`HeartRate5m` through `DeviceConfig`) **must** include `syncState: String` (`"PENDING_PUSH"` | `"SYNCED"`) so away-from-home BLE rows are pushed by `SyncCoordinator` and protected by `RetentionPruner`.
- [x] Enforce natural composite primary keys / unique indices matching `core/` so overlapping BLE or server syncs deduplicate idempotently with zero duplicates. For `SleepSessionEntity` + `SleepSegmentEntity`, use a deterministic natural key (`sessionKey = "$userId|$sourceDeviceMac|$isNap|$startTsUtc"`) or explicit transactional upsert so Room never triggers an autoincrement `ON DELETE CASCADE` wipe of `sleep_segments` on re-sync.
- [x] Implement `@Dao` interfaces under `data/local/dao/` (`ProfileDao`, `DailyNoteDao`, `BodyLogDao`, `DeviceConfigDao`, `TelemetryDao`, `DashboardDao`):
  - Reactive `Flow<T>` queries for UI strictly filtering `WHERE deleted_utc IS NULL`, including a `DashboardDao` sleep query fetching `local_date IN (:date, :nextDate)` to support `D-014` evening bedtime spillover on 24h Sleep views.
  - `getPendingPush()` queries returning all `syncState = 'PENDING_PUSH'` rows (including soft-deleted tombstones and unsynced away-from-home BLE telemetry).
  - `markSynced(...)`, `getPendingCount(): Flow<Int>` (covering user-editable mutations + unsynced telemetry batches) for the top status pill, and an atomic `remapLocalUserId(fromUserId: Long, toUserId: Long)` transaction for migrating offline-created local profiles when connecting to a server later.
- [x] Configure `WatchDatabase` with `exportSchema = true` exporting JSON schemas to `app/schemas/` and register in `AppContainer`.
- [x] Write `room-testing` + Robolectric DAO tests verifying:
  - Composite-key upsert deduplication across repeated inserts.
  - Soft-deleted rows are excluded from UI `Flow` queries but returned by `getPendingPush()`.
  - `getPendingCount()` updates reactively across `daily_notes`, `body_weight_logs`, `body_height_logs`, and `desired_device_configs`.

## Acceptance Criteria
- Room KSP compiles with zero schema/query warnings and exports `app/schemas/.../1.json`.
- All DAO Robolectric tests pass on JVM (`./gradlew testDebugUnitTest`).

## Evidence & Artifacts
- Exported Room schema v1: [`android_app/app/schemas/com.watchcompanion.app.data.local.WatchDatabase/1.json`](../../android_app/app/schemas/com.watchcompanion.app.data.local.WatchDatabase/1.json)
- Robolectric DAO & schema test report (5/5 passed): [`story-2.1-room-dao-tests.xml`](./artifacts/story-2.1-room-dao-tests.xml)
- Full Docker Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`): [`story-2.1-docker-gradle-gate.txt`](./artifacts/story-2.1-docker-gradle-gate.txt)
