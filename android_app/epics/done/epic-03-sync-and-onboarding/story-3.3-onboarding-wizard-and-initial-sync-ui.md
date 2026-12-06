# Story 3.3: First-Launch Onboarding Wizard & Initial Sync Overlay

**Epic:** [Epic 3 — Bidirectional Server Sync, Onboarding & Settings](./README.md)  
**Status:** `Completed`

## Scope
Build the complete Flow A first-launch onboarding experience defined in `android_app/ui_design.md` (Section 3): Welcome screen, Connect to Home Server (with live connection test), Profile Picker + Home Wi-Fi + Offline Retention step, Offline Local Profile creation path, and the Initial Sync progress overlay.

## Tasks
- [x] Build `WelcomeScreen`: brand emblem, 3 privacy bullets ("Works 100% offline", "Syncs with your home server", "Zero cloud accounts"), primary CTA (`Connect to Home Server`) and secondary outlined CTA (`Start Offline on This Phone`).
- [x] Build `ServerSetupScreen` (Step 1/3):
  - Inputs for Local Home Server URL, Optional Remote / VPN URL, and Optional API Token (password toggle).
  - Live `Test Connection` action calling `GET /api/v1/version` + `GET /api/v1/users` and rendering a live result card (`✓ Connected (LAN · v2 schema) · Found N profiles` or actionable error message).
- [x] Build `ProfileAndWifiScreen` (Steps 2–3/3):
  - Selectable profile cards displaying avatar/initials, display name, unit system (`Metric`/`Imperial`), assigned watch name (`primary_watch_name`), and last data timestamp (`last_sync_utc`). If the server has 0 profiles yet, show an inline "Create Profile on Server" form calling `POST /api/v1/users` (pre-filled from any existing local offline profile).
  - When transitioning from an existing offline-only local profile (`userId = -1L`) to a server profile, run `ProfileDao.remapLocalUserId(-1L, selectedServerUserId)` and `AvatarStorage.renameAvatar(-1L, selectedServerUserId)` before the initial push/pull so offline notes, body logs, and local avatars migrate without orphaning.
  - Home Wi-Fi SSID selector ("Use current Wi-Fi" button with graceful fallback note if location permission is declined).
  - Offline History retention selector chips (`1M*`, `3M`, `6M`, `1Y`, `2Y`, `3Y`).
  - `Sync & Open Dashboard` CTA.
- [x] Build `InitialSyncOverlay` showing live progress steps (`Daily summaries & Energy`, `Daily notes & body logs`, `Intraday vitals & sleep`) and progress bar (driven by paginated `page_days = 30` pull chunks) while hydrating Room, then navigating to `Today` (populated or empty state).
- [x] Build `LocalProfileSetupScreen` (Offline-only path): Name, Unit System (`Metric`/`Imperial`), Timezone, saving a local profile (`userId = -1L`) to Room and marking onboarding complete (note: the optional "Pair Watch Now" entry point is wired to the BLE Scan/Pair sheet in Epic 5 / Story 5.4 and defaults to "Skip for Now" during Epics 3–4).
- [x] Wire `PreferencesRepository.onboardingCompleted`, `SyncCoordinator`, and `BleHandoffController` into `WatchNavHost` and `StatusPill` so first launch routes to Onboarding, completed installs open straight to `Today`, and `StatusPill` reflects live Home/Away/Offline/Pending state.
- [x] Add `OnboardingViewModel` unit tests and Robolectric Compose UI tests covering both server-connected and offline-only flows.

## Acceptance Criteria
- Misconfigured server URLs or invalid `401` tokens are caught on Step 1 before proceeding.
- Starting offline works with zero network connectivity and zero server configuration.
- Completing onboarding sets `onboardingCompleted = true` so subsequent launches open straight to `Today`.

## Evidence & Artifacts
- [`story-3.3-onboarding-vm-tests.xml`](./artifacts/story-3.3-onboarding-vm-tests.xml) — `OnboardingViewModelTest` (2/2 passing: 401 auth error → valid profile fetch, offline sentinel local profile flow).
- [`story-3.3-onboarding-ui-tests.xml`](./artifacts/story-3.3-onboarding-ui-tests.xml) — `OnboardingScreensUiTest` (3/3 passing: Welcome CTA, ServerSetup success/error continue gating).
- [`story-3.4-gradle-verification-gate.txt`](./artifacts/story-3.4-gradle-verification-gate.txt) — Full verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`).
