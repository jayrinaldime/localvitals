# Story 3.2: SyncCoordinator, Conflict Merger & Foreground Sync Lifecycle

**Epic:** [Epic 3 — Bidirectional Server Sync, Onboarding & Settings](./README.md)  
**Status:** `Completed`

## Scope
Implement the foreground-triggered bidirectional `SyncCoordinator` (`AD-005`) orchestrating push-then-pull cycles, deterministic LWW + `daily_notes` field-level merge, tombstone propagation, bidirectional avatar sync, `RetentionPruner` execution after pull, and foreground lifecycle triggers (app open/resume, pull-to-refresh, explicit Sync tap, and non-blocking post-save trigger when online) wired through `AppContainer`. No background `WorkManager` sync jobs run in MVP v1.

## Tasks
- [x] Implement pure, testable `ConflictMerger` (`data/sync/ConflictMerger.kt`):
  - **`daily_notes` field-level merge:** When both local (`PENDING_PUSH`) and server have edits for the same `(userId, localDate)`, preserve non-null fields present on only one side (e.g., server sleep timestamps + phone tags/notes) and resolve same-field conflicts via `updated_utc` LWW.
  - **Tombstone precedence:** If `deletedUtc` on either side is newer than the other side's `updatedUtc`, tombstone wins.
  - **Body logs & desired configs:** Keyed by `(userId, clientUuid)` / `(deviceMac, configKey)` using `updatedUtc` LWW + `deletedUtc`.
- [x] Implement `SyncCoordinator` (`data/sync/SyncCoordinator.kt`) guarded by a `Mutex` to prevent concurrent sync overlaps:
  1. Resolve active server endpoint (`LocalLan` / `RemoteVpn`).
  2. Push any pending profile metadata (`UserProfileEntity.profileSyncState = "PENDING_PUSH"` via `PUT /api/v1/users/{id}`) and any pending local watch assignments (`DeviceAssignmentEntity.syncState = "PENDING_PUSH"` via `POST /api/v1/users/{id}/devices`) **before** `mobile/push` so server-side `desired_device_configs` checks succeed and offline unit edits are not reverted on pull.
  3. Gather `PENDING_PUSH` mutations (notes, body weight/height, desired configs, and unsynced away-from-home BLE telemetry grouped by `source_device_mac` — issuing one `POST /api/v1/sync/mobile/push?user=<slug>` per watch MAC when multiple watches have pending telemetry, matching `MobileSyncPushRequest.telemetry`).
  4. Mark accepted records `SYNCED`.
  5. Call `GET /api/v1/sync/mobile/pull?user=<slug>` with the active user's `SyncCursorEntity.sinceUtc` cursor, configured `retention_days`, and `page_days = 30` (looping on `cursor = next_cursor` while `has_more == true` on multi-month/multi-year pulls). When `retentionDays` is expanded (`newRetentionDays > oldRetentionDays`), reset `sinceUtc = 0` so the server backfills older intraday & Energy Score rows instead of filtering them out by the old cursor.
  6. Merge pulled records into Room via `ConflictMerger` in an atomic Room transaction (including `assigned_watches[].last_sync_utc` → `DeviceEntity.lastServerWatchSyncUtc`) and advance `SyncCursorEntity` (`sinceUtc`, `lastServerSyncUtc`) for the active `userId`.
  7. Reconcile profile avatar using `profile.avatar_updated_utc` from `MobileSyncPullResponse` (download newer via `GET /avatar`, upload `PENDING_UPLOAD` via `PUT /avatar`, or delete `PENDING_DELETE` via `DELETE /avatar`).
  8. Run `RetentionPruner` to prune old `SYNCED` intraday rows.
  9. Expose live `StateFlow<SyncProgress>` (`Idle`, `Pushing`, `Pulling(percent)`, `Synced`, `Error`) for the top status pill and Initial Sync overlay.
- [x] Wire foreground-only sync triggers in `AppContainer` / `MainActivity` (`AD-005`):
  - `triggerForegroundSync()` (non-blocking launch on `applicationScope`, coalesced via `Mutex`) called on app open/resume (when online) and after local writes while the app is open.
  - Explicit `syncNow()` called by pull-to-refresh (`Today` / `Logs`), `Settings → Sync with Server`, and `SyncStatusBottomSheet`.
  - No `WorkManager` periodic background sync jobs or foreground services.
- [x] Write comprehensive JUnit 5 unit tests:
  - `mergeDailyNote_preservesPhoneTagsWhenServerUpdatesSleepTimes`
  - `mergeDailyNote_tombstoneWinsWhenNewerThanEdit`
  - `syncCoordinator_queuesOfflineAndPushesOnReconnect`
  - `syncCoordinator_prunesOldSyncedTelemetryButKeepsPending`

## Acceptance Criteria
- Concurrent phone + web edits to different fields of `daily_notes` merge with zero data loss.
- Failed/offline sync attempts leave `PENDING_PUSH` rows intact and push cleanly on the next foreground sync (app open/resume, pull-to-refresh, or manual Sync tap).
- All unit and `MockWebServer` tests pass.

## Evidence & Artifacts
- [`story-3.2-conflict-merger-tests.xml`](./artifacts/story-3.2-conflict-merger-tests.xml) — `ConflictMergerTest` (5/5 passing: field-level daily_notes merge, LWW collision, tombstones, body logs).
- [`story-3.2-sync-coordinator-tests.xml`](./artifacts/story-3.2-sync-coordinator-tests.xml) — `SyncCoordinatorTest` (2/2 passing: offline queue → reconnect push/pull + avatar sync, post-pull retention pruning).
- [`story-3.4-gradle-verification-gate.txt`](./artifacts/story-3.4-gradle-verification-gate.txt) — Full verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`).
