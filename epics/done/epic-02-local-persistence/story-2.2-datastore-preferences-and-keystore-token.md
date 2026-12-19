# Story 2.2: DataStore Preferences & Android Keystore AES-GCM Token Storage

**Epic:** [Epic 2 — Local Persistence, Preferences & Offline Data Layer](./README.md)  
**Status:** `Completed`

## Scope
Implement coroutine-safe Jetpack DataStore Preferences for app configuration (server URLs, Home Wi-Fi SSIDs, active profile, retention window, theme mode, onboarding state, client ID) and a hardware-backed Android Keystore AES-GCM wrapper for `WATCH_API_TOKEN` (zero deprecated `EncryptedSharedPreferences`).

## Tasks
- [x] Implement `PreferencesRepository` (`data/prefs/PreferencesRepository.kt`) backed by Jetpack DataStore (`Flow<AppPreferences>`) storing:
  - `localServerUrl: String` (LAN `web_dashboard` URL)
  - `remoteServerUrl: String` (optional Remote/VPN URL)
  - `homeWifiSsids: Set<String>`
  - `activeUserId: Long?` / `activeUserSlug: String?`
  - `retentionDays: Int` (default `30`, allowed `30 | 90 | 180 | 365 | 730 | 1095`)
  - `dailyStepsGoal: Int` (default `10_000`)
  - `themeMode: ThemeMode` (`SYSTEM` default, `LIGHT`, `DARK`)
  - `onboardingCompleted: Boolean`
  - `clientId: String` (stable UUID generated once per install for `mobile_sync_clients`)
  - `lastWatchSyncUtc: Long?` (per-user server sync cursors and `lastServerSyncUtc` live in `SyncCursorEntity` keyed by `userId` so profile switching preserves independent watermarks)
- [x] Implement `SecureTokenStore` (`data/prefs/SecureTokenStore.kt`) using `AndroidKeyStore` (`KeyGenParameterSpec`, `AES/GCM/NoPadding`, 256-bit key, random 12-byte IV stored alongside ciphertext in a dedicated DataStore excluded from Auto Backup via `data_extraction_rules.xml` / `backup_rules.xml`) with an injectable `CipherProvider` interface for pure JVM unit testing. Catch `GeneralSecurityException` on decrypt (e.g., after device restore) to clear corrupted ciphertext and return `null` cleanly instead of crashing.
- [x] Wire `PreferencesRepository` and `SecureTokenStore` into `AppContainer`, and bind `PreferencesRepository.themeMode` into `MainActivity` / `WatchTheme` so saved theme preferences take effect immediately.
- [x] Add unit tests covering:
  - Default preferences (`retentionDays = 30`, `themeMode = SYSTEM`).
  - Updating/clearing URLs, Home Wi-Fi SSIDs, retention window, and active profile.
  - Encrypt/decrypt round-trip and clear behavior of `SecureTokenStore` (ensuring plaintext token is never persisted).

## Acceptance Criteria
- `WATCH_API_TOKEN` is never stored in plaintext preferences or logged anywhere.
- No deprecated `security-crypto` / `EncryptedSharedPreferences` dependencies are used.
- All unit tests and `ktlintCheck`/`detekt`/`lintDebug` pass.

## Evidence & Artifacts
- `PreferencesRepositoryTest` JUnit 5 report (4/4 passed): [`story-2.2-preferences-tests.xml`](./artifacts/story-2.2-preferences-tests.xml)
- `SecureTokenStoreTest` JUnit 5 report (3/3 passed): [`story-2.2-secure-token-tests.xml`](./artifacts/story-2.2-secure-token-tests.xml)
- Full Docker Gradle verification gate: [`story-2.1-docker-gradle-gate.txt`](./artifacts/story-2.1-docker-gradle-gate.txt)
