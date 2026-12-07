# Epic 16: Navigation Simplification — Top-Right Profile Header & Watch-in-Settings Consolidation

**Status:** `Completed`

## Goal
Simplify top-level Android navigation so the floating bottom pill is reserved exclusively for daily health-tracking views (`Today`, `Logs`, and future daily domains like `Workout` / `Diet`), while consolidating **Profile**, **Watch** hardware controls, and **App/Server Settings** into one unified **Settings** destination launched from a tappable **top-right Profile Avatar** in `WatchTopBar`:
1. Move the Profile Avatar to the **top-right** of `WatchTopBar` (with an optional subtle low-battery indicator dot) as the entry point to **Settings**, pushing `WatchRoute.Settings` as a full-screen destination with a `← Settings` top bar (hiding `FloatingNavPill`).
2. Remove `Watch` and `Settings` from `FloatingNavPill` so only daily-use tabs (`Today`, `Logs`) remain, sized and centered cleanly for 2 tabs.
3. Merge `WatchScreen` controls into `SettingsScreen` directly below **Profile** — showing **Profile** first, immediately followed by **Watch** hardware (`WatchPairedCard` with tappable battery pill → `MetricType.BATTERY` and `Find Watch`, or `WatchEmptyStateCard` + `BlePairingSheet` when unpaired), **Watch Sensor Settings**, and **Battery Alerts**, followed by **Server & Sync**, **Home Wi-Fi**, **Offline Storage**, and **Theme & About**.
4. Update low-battery notification deep-links (`WatchBatteryNotifier` / `MainActivity` / `WatchNavHost`), `TodayScreen` empty-state "Pair a Watch" CTA, dead code, UI design docs, and automated tests.

## Storyboard — Streamlined Navigation & Unified Profile/Watch/Settings Hub

```mermaid
flowchart TD
    TOP["WatchTopBar<br/>Left: Active Tab Title · Right: Tappable Profile Avatar<br/>(Optional Low-Battery Dot)"] -->|"Tap Avatar"| SET["SettingsScreen (Full-Screen, ← Back, No Pill)<br/>1. Profile<br/>2. Watch (Battery Pill, Find Watch, Pair)<br/>3. Watch Sensor Settings & Battery Alerts<br/>4. Server & Sync · Home Wi-Fi · Storage · Theme"]
    SET -->|"Tap Battery Pill"| BAT["MetricDetailScreen (BATTERY)"]
    SET -->|"Tap Open-Source Licenses"| LIC["OpenSourceLicensesScreen"]
    PILL["FloatingNavPill (Daily Tabs Only)<br/>Today · Logs<br/>(Compact Centered Pill)"] --> TODAY["TodayScreen"]
    PILL --> LOGS["LogsScreen"]
    TODAY -->|"Empty State: Pair a Watch"| SET
    NOTIF["Low-Battery Notification Tap"] --> SET
```

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 16.1](./story-16.1-top-right-profile-header-and-daily-nav-pill.md) | Top-Right Profile Header Navigation & Streamlined Daily `FloatingNavPill` | `[x]` Completed |
| [Story 16.2](./story-16.2-merge-watch-controls-into-settings-screen.md) | Merge Watch Hardware, Sensor Settings & Battery Alerts into `SettingsScreen` | `[x]` Completed |
| [Story 16.3](./story-16.3-deeplinks-cleanup-docs-and-verification.md) | Deep-Link Migration, Cross-Tab CTAs, Cleanup & Automated Verification | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)

Run via `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` (using `FakeWatchSimulator` + `MockWebServer` + Robolectric + Compose UI tests):
- [x] **Header & Bottom Pill Navigation:** `WatchAppShellTest` verifies `FloatingNavPill` renders only daily tabs (`Today`, `Workout`, `Logs`; no `Watch` or `Settings` tabs), `WatchTopBar` renders the title on the left and tappable Profile Avatar on the top-right, tapping the avatar opens `SettingsScreen` with a `←` back button while hiding `FloatingNavPill`, and pressing back returns to the previous tab.
- [x] **Merged Settings Layout & Watch Controls:** `WatchScreenUiTest` verifies section ordering (**Profile** → **Watch** → **Sensor Settings** → **Battery Alerts** → **Server** → **Local Wi-Fi** → **Offline Storage** → **Theme & About**), unpaired `Scan & Pair` + `BlePairingSheet`, paired `Find Watch`, tappable battery pill → `MetricType.BATTERY`, sensor config updates, and low-battery threshold controls all work inside `SettingsScreen`.
- [x] **Deep-Links & Cross-Tab CTAs:** Unit and Compose UI tests verify low-battery notification intent (`requestedTab`) and `TodayScreen` empty-state "Pair a Watch" CTA navigate cleanly to `Settings` without referencing `TopLevelTab.WATCH` or `WatchRoute.Watch`.

## User Acceptance Criteria (On-Device APK Testing)

Install the Epic 16 APK on your Android 15–17 phone and verify:
- [ ] **Clean 2-Tab Floating Pill:** `FloatingNavPill` shows only **Today** and **Logs**, centered and well-proportioned above the gesture bar in both Dark and Light modes.
- [ ] **Top-Right Profile Avatar:** On **Today** and **Logs**, the tab title sits on the left and your profile avatar (or initials) sits on the top-right; tapping it smoothly opens **Settings** with a `←` back arrow and hides the bottom pill.
- [ ] **Profile-First + Watch-Second Settings:** Inside **Settings**, **Profile** appears first, followed immediately by your paired **Watch** card (tappable battery pill opening Battery History + `Find Watch`), **Watch Sensor Settings**, and **Battery Alerts**, then **Server & Sync**, **Home Wi-Fi**, **Offline Storage**, and **Theme & About**.
- [ ] **Pairing & Deep-Links:** In an unpaired state, tapping "Pair a Watch" on `Today` opens `Settings` where `Scan & Pair` works; tapping a low-battery notification opens `Settings` cleanly.

## Out of Scope
- Adding new bottom tabs (`Workout` / `Diet` are tracked in Epics 8–15).
- Adding external BLE peripherals (smart scale, blood pressure cuff, etc. — separate roadmap specs).
