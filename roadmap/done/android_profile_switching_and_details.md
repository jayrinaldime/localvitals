# Roadmap: Android App — Profile Switching, Creation & Core Profile Details

**Status:** Done (`AD-016`)  
**Target Area:** `android_app/` (`SettingsScreen`, `SettingsViewModel`, `OnboardingViewModel`, `SyncCoordinator`, `ProfileDao`, `WatchBleManager`, `strings.xml`)

---

## Problem Statement

1. **Profile switching is unreachable after onboarding:**  
   [`ProfileEditorSheet`](../android_app/app/src/main/java/com/watchcompanion/app/ui/settings/SettingsScreen.kt) already renders a profile switcher when `profiles.size > 1`, but [`OnboardingViewModel.startInitialServerSync()`](../android_app/app/src/main/java/com/watchcompanion/app/ui/onboarding/OnboardingViewModel.kt) only inserts the single selected profile into Room, and [`SyncCoordinator`](../android_app/app/src/main/java/com/watchcompanion/app/data/sync/SyncCoordinator.kt) never refreshes `GET /api/v1/users`. As a result, Room only ever contains 1 profile and users cannot switch profiles after onboarding.
2. **No post-onboarding profile creation or offline-to-server linking:**  
   Users cannot create a new profile from the Android app after onboarding, nor link an offline-only sentinel profile (`OFFLINE_USER_ID = -1L`) to a server profile later from Settings.
3. **Missing core profile fields:**  
   `ProfileEditorSheet` only exposes Avatar, Display Name, Units (`Metric` / `Imperial`), and Timezone, even though `UserProfileEntity`, `MobileProfileSnapshotDto`, and `UserUpdateRequestDto` already include `birth_year` and `sex` (used by the Web Dashboard and AI health insights).
4. **Hardware & telemetry isolation on switch:**  
   Switching profiles must cleanly display the newly selected profile's health data and route BLE watch sync and controls strictly to that profile's own assigned hardware without cross-profile telemetry bleed.

---

## Proposed Solution

### 1. Sync & Cache All Server Profiles (`OnboardingViewModel`, `SyncCoordinator`, `ProfileDao`)
- **Populate all profiles during onboarding:** Upsert all `serverProfiles` fetched during onboarding into Room (not just the single selected profile).
- **Refresh profile directory on sync:** Fetch `GET /api/v1/users` during `SyncCoordinator` server syncs (and on demand when opening the Profile sheet in Settings if online), upserting remote metadata while preserving any local `PENDING_PUSH` profile edits and local avatar state.
- **Reconcile device assignments:** In `SyncCoordinator.upsertAssignedWatches(userId, watches)`, deactivate stale `SYNCED` `DeviceAssignmentEntity` rows that were unassigned on the server while keeping `PENDING_PUSH` local assignments intact.

### 2. First-Class Profile Switching & Hardware Isolation (`SettingsScreen`, `SettingsViewModel`, `WatchBleManager`, `SyncCoordinator`)
- **Profile switcher UI:** Surface a clear profile switcher under **Settings → Profile** listing all synced profiles (avatar/initials, display name, active indicator, and assigned watch summary if available).
- **Safe profile switch flow:**
  - Stop any active BLE operation or live measurement (`0x6A` / disconnect) cleanly before switching.
  - Update `activeUserId` and `activeUserSlug` in `PreferencesRepository` so **Today**, **Logs** (Daily Notes & Body), **Watch**, **MetricDetail**, and **Settings** immediately display the newly active profile's cached Room data.
  - Trigger `SyncCoordinator.triggerForegroundSync()` (performing a full backfill if the newly active profile has no `SyncCursorEntity` yet) to pull that profile's telemetry, notes, body logs, avatar, and `assignedWatches`.
- **Hardware & telemetry scoping:**
  - Ensure `WatchBleManager` and `WatchScreen` strictly sync and control the active profile's own assigned watch(es) via `getActiveAssignments(activeUserId)` / `observeActiveAssignments(activeUserId)`.
  - Fix cross-profile telemetry scoping in `SyncCoordinator.collectPendingTelemetryByMac(userId)`: filter pending `battery_readings`, `device_configs`, and `desired_device_configs` to MACs assigned to `userId` so unsynced offline BLE data from Profile A is never pushed under Profile B.
- **Offline-to-server linking from Settings:** Support linking an offline-only (`OFFLINE_USER_ID = -1L`) profile to a server profile from Settings using `UserMigrationDao.remapLocalUserId(...)`.

### 3. Add New Profile from Mobile (`SettingsScreen`, `SettingsViewModel`)
- Add an **"Add Profile"** action in **Settings → Profile** opening a bottom sheet/form to create a new server profile (`POST /api/v1/users`) with:
  - Display Name (required)
  - Units (`Metric` / `Imperial`)
  - Timezone
  - Birth Year (optional)
  - Sex (optional)
- On success, upsert the new profile into Room, switch to it immediately, and trigger sync. If offline or unreachable, show an inline error explaining that server connectivity is required to create a profile.
- Keep permanent profile deletion web-only for mobile safety.

### 4. Core Profile Fields Parity (`SettingsScreen`, `SettingsViewModel`, `SyncCoordinator`, `strings.xml`)
- Extend `ProfileEditorSheet` and `SettingsViewModel.updateActiveProfileDetails(...)` to edit the core personal profile fields:
  - **Avatar** (existing)
  - **Display Name** (required, existing)
  - **Units** (`Metric` / `Imperial`, existing)
  - **Timezone** (existing)
  - **Birth Year** (optional integer `1900–2100`, with computed `~Age` helper text matching Web `ProfileModal.tsx`)
  - **Sex** (optional selector: `Not specified` / `Male` / `Female` / `Other` → `null` / `"male"` / `"female"` / `"other"`)
- Keep admin/advanced fields (**Profile Slug**, **Multi-Watch Merge Rule**, **Default Profile**) web-only.
- **Serialization note:** `UserUpdateRequestDto` must serialize explicit `null` values when the user clears an existing `birthYear` or `sex` back to empty/unspecified (FastAPI `UserUpdateRequest` uses `model_fields_set`, so omitting a key leaves the old server value intact).
- Externalize all new UI strings in `android_app/app/src/main/res/values/strings.xml` (`AD-007`).

---

## Acceptance Criteria

- [ ] Onboarding and foreground server sync populate Room with all server profiles from `GET /api/v1/users`, so the profile switcher in **Settings → Profile** shows all available profiles.
- [ ] Switching profiles immediately updates **Today**, **Logs**, **Watch**, and **Settings** to show the selected profile's data and triggers a foreground sync (including full backfill on first switch).
- [ ] BLE watch sync, Find Watch, Live Measurements, and Sensor Settings strictly target the active profile's own assigned watch(es), and `SyncCoordinator` scopes pending battery/device config pushes to the active profile's assigned MACs.
- [ ] Users can create a new profile from **Settings → Profile** via `POST /api/v1/users`, which inserts it into Room and switches to it.
- [ ] `ProfileEditorSheet` supports viewing, editing, and clearing **Birth Year** (`1900–2100` with `~Age` preview) and **Sex** (`Not specified` / `Male` / `Female` / `Other`), syncing bidirectionally with `PUT /api/v1/users/{id}`.
- [ ] All new UI strings are defined in `strings.xml`, unit tests cover profile directory sync, MAC-scoped telemetry push, profile creation/switching, and `birthYear`/`sex` updates, and `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` passes.
