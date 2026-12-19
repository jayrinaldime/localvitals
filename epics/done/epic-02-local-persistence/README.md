# Epic 2: Local Persistence, Preferences & Offline Data Layer

**Status:** `Completed`

## Goal
Build the offline-first local storage engine in `android_app/` using Room (KSP) mirroring `core/`'s `v2+` schema with sync flags and soft-delete tombstones, Jetpack DataStore for user/server settings, Android Keystore AES-GCM for encrypted `WATCH_API_TOKEN` storage, private internal WebP avatar storage (`context.filesDir/avatars/`), and `RetentionPruner` for configurable `1M`–`3Y` local history pruning.

## Storyboard — Offline Write & Retention Lifecycle

```mermaid
flowchart TD
    UI["Compose UI / BLE Sync"] -->|"Write Immediately"| ROOM[("Room SQLite DB<br/>syncState = PENDING_PUSH<br/>updatedUtc = now()")]
    ROOM -->|"Flow<T> Reactive Stream"| UI
    ROOM -->|"Foreground Sync Trigger<br/>(App Open / Pull-to-Refresh / Save)"| WM["SyncCoordinator (In-Process)"]
    WM -->|"Push + Pull Succeeds"| MARK["Mark SYNCED<br/>Update syncCursor"]
    MARK --> PRUNE["RetentionPruner<br/>Delete SYNCED intraday rows < today - retentionDays<br/>NEVER delete PENDING_PUSH"]
```

- **Zero Blocking on Network:** Every user edit and BLE sync persists immediately to Room first.
- **Tombstone Integrity:** Deleting a synced note/weight/height sets `deletedUtc` + `PENDING_PUSH` so deletes propagate to the server while hiding the row from UI queries (`WHERE deleted_utc IS NULL`).
- **No SQLite BLOBs:** Profile avatars live as `256×256` EXIF-stripped WebP files under `context.filesDir/avatars/`.

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 2.1](./story-2.1-room-database-entities-and-daos.md) | Room Database, Entities, DAOs & Schema Tests | `[x]` Completed |
| [Story 2.2](./story-2.2-datastore-preferences-and-keystore-token.md) | DataStore Preferences & Android Keystore AES-GCM Token Storage | `[x]` Completed |
| [Story 2.3](./story-2.3-offline-avatar-storage-and-retention-pruner.md) | Offline WebP Avatar Storage & RetentionPruner | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)

Run via `./gradlew testDebugUnitTest` (`room-testing` + Robolectric + JUnit 5):
- [x] **Room Schema & Deduplication:** In-memory Room tests verify every entity/DAO compiles with exported schema JSON, natural composite keys deduplicate overlapping watch telemetry inserts with 0 duplicates, and `getPendingCount()` updates reactively across all mutable tables.
- [x] **Soft-Delete Tombstones:** DAO tests verify rows with `deletedUtc != null` are excluded from all UI `Flow<T>` queries (`WHERE deleted_utc IS NULL`) while still returned by `getPendingPush()`.
- [x] **DataStore & Encrypted Token Store:** Unit tests verify default preferences (`retentionDays = 30`, `themeMode = SYSTEM`), round-trip persistence of URLs/SSIDs/profile, and AES-GCM encrypt/decrypt/clear round-trip in `SecureTokenStore` (asserting plaintext token is never stored).
- [x] **Avatar Storage & `RetentionPruner`:** Deterministic `Clock`-injected tests verify `AvatarStorage` write/read/delete under `filesDir/avatars/` and verify `RetentionPruner` deletes `SYNCED` intraday rows older than `30|90|180|365|730|1095` days while **never** pruning `PENDING_PUSH` rows of any age.

## User Acceptance Criteria (On-Device APK Testing)

Install the Epic 2 APK on your Android 15–17 phone and verify local persistence foundation (interactive Settings, Token, and Photo Picker UI checks run in Epic 3 once `SettingsScreen` is built):
- [ ] **Room DB & DataStore Initialization:** App launches cleanly with the Room SQLite database (`WatchDatabase`), Jetpack DataStore (`PreferencesRepository`), and `SecureTokenStore` initialized in `AppContainer` with zero crashes.
- [ ] **Clean Relaunch Stability:** Force-close and relaunch the app (including in Airplane Mode) and confirm navigation across all 4 tabs remains smooth with zero storage/network errors.
- [ ] **Automated Verification Gate:** Review the passing `room-testing` / Robolectric DAO, `SecureTokenStore`, `AvatarStorage`, and `RetentionPruner` test logs linked in the story artifacts.

## Out of Scope
- Retrofit HTTP networking & server push/pull logic (Epic 3).
- User-facing forms and screens (Epics 3, 4, 6).
