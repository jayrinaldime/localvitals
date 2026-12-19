# Story 3.4: Settings Tab, Profile/Avatar Editor & Open-Source Licenses

**Epic:** [Epic 3 — Bidirectional Server Sync, Onboarding & Settings](./README.md)  
**Status:** `Completed`

## Scope
Build the `Settings` tab (`ui_design.md` Section 5.5) providing profile switching and offline-first Photo Picker avatar editing, server URL & encrypted token configuration, Home Wi-Fi SSID management, offline retention selector with local DB diagnostics, 3-way Theme selector (`System`/`Light`/`Dark`), `BuildConfig` version info, and the offline `AboutLibraries` Open-Source Licenses screen.

## Tasks
- [x] Build `SettingsScreen` & `SettingsViewModel` organized into the 5 sections from `ui_design.md`:
  1. **PROFILE:** Active profile card with `256×256` WebP avatar (Coil 3) or initials fallback; tap to open Profile Switcher / Edit Profile modal (pick/remove avatar via Android's permissionless `PickVisualMedia` Photo Picker, edit unit system/profile details — marking `UserProfileEntity.profileSyncState = "PENDING_PUSH"` so offline edits persist and push via `PUT /api/v1/users/{id}` before the next `mobile/pull` instead of being reverted).
  2. **SERVER & SYNC:** Local LAN URL + reachability dot, Remote/VPN URL + standby/active dot, API Token status (`Configured ✓` / `Not set`), pending local changes count, edit sheet (with Test Connection), and `Sync with Server` button.
  3. **HOME WI-FI BLE HANDOFF:** Manage configured Home Wi-Fi SSIDs (add current SSID / manual add / remove) and display live handoff status from `BleHandoffController` (`Story 3.1`: `At Home (Paused)` vs `Away (Phone BLE Active)`).
  4. **OFFLINE STORAGE:** Retention window selector (`1M`, `3M`, `6M`, `1Y`, `2Y`, `3Y`) triggering `RetentionPruner` when shortened or resetting `since_utc = 0` for a paginated backfill pull when expanded + live `Local DB: X.X MB (N days)` diagnostic readout.
  5. **THEME & ABOUT:** 3-way segmented selector (`System`, `Light`, `Dark`), `Version: vX.Y.Z (code)` from `BuildConfig`, and `Open-Source Licenses ›` navigation row.
- [x] Build `OpenSourceLicensesScreen` powered by `AboutLibraries` Compose UI (100% offline, tap any dependency to inspect full license text).
- [x] Add unit tests for `SettingsViewModel` (retention window change, theme update, avatar update setting `PENDING_UPLOAD`, token save/clear).

## Acceptance Criteria
- Changing Theme updates the entire app immediately without restarting `MainActivity`.
- Picking a profile photo saves a `256×256` WebP file under `filesDir/avatars/`, displays offline immediately, and marks `avatarSyncState = PENDING_UPLOAD`.
- Open-Source Licenses screen renders offline with all bundled dependencies.

## Evidence & Artifacts
- [`story-3.4-settings-vm-tests.xml`](./artifacts/story-3.4-settings-vm-tests.xml) — `SettingsViewModelTest` (1/1 passing: theme, retention, profile `PENDING_PUSH`, avatar `PENDING_DELETE`, token save/clear).
- [`story-3.4-gradle-verification-gate.txt`](./artifacts/story-3.4-gradle-verification-gate.txt) — Full verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`).
