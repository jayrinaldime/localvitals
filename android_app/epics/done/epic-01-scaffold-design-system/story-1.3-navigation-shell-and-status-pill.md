# Story 1.3: Navigation Shell, Frosted Pill Bar & Persistent Status Pill

**Epic:** [Epic 1 — Project Scaffold, Quality Toolchain & Design System](./README.md)  
**Status:** `Completed`

## Scope
Build the Navigation Compose graph with type-safe `@Serializable` routes, the floating frosted translucent bottom navigation pill (using Haze) for the 4 top-level destinations (`Today`, `Logs`, `Watch`, `Settings`), and the persistent tappable Top Status Pill with its Sync Status modal bottom sheet.

## Tasks
- [x] Define type-safe `@Serializable` routes in `ui/navigation/Routes.kt`:
  - Onboarding flow routes (`Welcome`, `ServerSetup`, `ProfileAndWifi`, `LocalProfile`, `InitialSync`).
  - Main 4 tabs (`Today`, `Logs`, `Watch`, `Settings`).
  - Level-2 Metric Detail routes (`MetricDetail(metricType, initialDate)`).
- [x] Build `WatchNavHost` supporting conditional start destination (Onboarding vs `Today` based on setup completion) and smooth tab switching that preserves tab state. During Epic 1 (before Epics 2–3), default to `Today` with lightweight placeholder tab screens and in-memory `ThemeMode.SYSTEM` / `StatusPill` state (re-wired to `PreferencesRepository` in Epic 2 and `SyncCoordinator`/`BleHandoffController` in Epic 3).
- [x] Build the floating translucent bottom navigation pill (`FloatingNavPill`) using **Haze (`dev.chrisbanes.haze`)** positioned above the Android gesture bar (`navigationBarsPadding()`) with a clean semi-transparent `Surface` fallback.
- [x] Build `WatchTopBar` with an optional compact profile avatar/initials slot (`ui_design.md` Section 7 Rule 5) and the persistent tappable `StatusPill` supporting all 4 visual states from `ui_design.md`:
  - `● Home · Synced <rel>` (Emerald)
  - `● Away · VPN Synced` (Sky)
  - `● Offline · N pending` (Amber)
  - `○ Local Only` (Muted)
  - Live progress states (`Syncing watch via BLE…`, `Syncing server…`).
- [x] Build `SyncStatusBottomSheet` opened on tapping `StatusPill` showing current connection mode, last watch sync, last server sync, pending queue count, and a quick "Sync Now" trigger.
- [x] Add Robolectric + `compose-ui-test-junit4` tests verifying all 4 status pill states and tab navigation switching.

## Acceptance Criteria
- All 4 tabs navigate cleanly without clipping behind status or gesture navigation bars.
- Tapping the top status pill opens the Sync Status sheet from any top-level tab.
- All lint and JVM UI tests pass.

## Evidence & Artifacts
- [`artifacts/story-1.3-nav-status-pill-ui-tests.xml`](./artifacts/story-1.3-nav-status-pill-ui-tests.xml) — Robolectric + `compose-ui-test-junit4` `WatchAppShellTest` results (`5/5` passed: 4-tab switching, all 4 `StatusPill` states, and `SyncStatusBottomSheet` interaction).
