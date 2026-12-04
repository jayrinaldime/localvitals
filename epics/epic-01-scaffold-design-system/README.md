# Epic 1: Project Scaffold, Quality Toolchain & Design System

**Status:** `Completed`

## Goal
Establish the Gradle Kotlin DSL project inside `android_app/`, wire the automated formatting/linting/testing toolchain (`ktlint`, Compose rules, `detekt`, `lintDebug`, JUnit 5) inside `Dockerfile.builder`, configure manual `AppContainer` DI, and build the Material 3 `WatchTheme` (1:1 visual parity with `web_dashboard/frontend/src/index.css`) plus the 4-tab frosted floating pill navigation shell and persistent top status pill.

## Storyboard — App Shell & Visual System

```mermaid
flowchart LR
    A["App Launch<br/>(WatchCompanionApp + AppContainer)"] --> B["Edge-to-Edge Canvas<br/>(Dark #090C12 / Light #F8FAFC)"]
    B --> C["Top App Bar + Persistent Status Pill<br/>(Home / Away / Offline / Local Only)"]
    C -->|"Tap Status Pill"| D["Sync Status Bottom Sheet"]
    B --> E["Active Tab Content<br/>(Today · Logs · Watch · Settings)"]
    B --> F["Floating Frosted Pill Bottom Nav<br/>(Haze Backdrop Blur)"]
```

- **Visual Parity:** Dark & Light palettes match `web_dashboard/frontend/src/index.css` identically (`dynamicColor = false`).
- **Ergonomics:** Edge-to-edge `WindowInsets`, `24–28dp` corner radii, tonal surfaces without heavy box borders, and tabular numerals (`tnum`) on all numeric metrics.
- **Extensibility:** Type-safe `@Serializable` Navigation Compose routes support onboarding, 4 top-level tabs, and Level-2 metric detail screens.

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 1.1](./story-1.1-gradle-scaffold-and-ci-toolchain.md) | Gradle Project Scaffold, CI Toolchain & AppContainer | `[x]` Completed |
| [Story 1.2](./story-1.2-design-system-and-theme.md) | Material 3 WatchTheme, Color Tokens & Theme Modes | `[x]` Completed |
| [Story 1.3](./story-1.3-navigation-shell-and-status-pill.md) | Navigation Shell, Frosted Pill Bar & Persistent Status Pill | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)

Run via `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug`:
- [x] **Build & Toolchain:** Gradle project compiles cleanly with `minSdk = 35`, `compileSdk = 37`, `targetSdk = 37`; `ktlintCheck` (with Compose rules), `detekt`, and `lintDebug` report 0 errors.
- [x] **Theme & Token Parity:** JUnit 5 tests verify `WatchTheme` Dark and Light color palettes match exact `web_dashboard/frontend/src/index.css` hex tokens, `dynamicColor` is disabled, and `ThemeMode` (`SYSTEM`/`LIGHT`/`DARK`) resolves deterministically.
- [x] **Navigation & Status Pill UI Tests:** Robolectric + `compose-ui-test-junit4` tests verify all 4 tabs (`Today`, `Logs`, `Watch`, `Settings`) render & switch cleanly, all 4 `StatusPill` states (`Home`, `Away/VPN`, `Offline + pending count`, `Local Only`) display correct labels/badges, and tapping the pill opens `SyncStatusBottomSheet`.

## User Acceptance Criteria (On-Device APK Testing)

Install the Epic 1 APK (via Obtainium `android-latest` or GitHub Actions artifact) on an Android 15–17 phone and verify:
- [ ] **Clean Launch & Edge-to-Edge:** App installs and opens with zero crashes; canvas extends cleanly behind the status bar and gesture navigation bar with readable system icons.
- [ ] **Floating Frosted Pill Navigation:** All 4 tabs (`Today`, `Logs`, `Watch`, `Settings`) switch smoothly via the floating frosted pill bar with no overlap or clipping behind the gesture bar.
- [ ] **Persistent Top Status Pill:** The status pill is visible in the top bar on every tab; tapping it opens the Sync Status bottom sheet cleanly and dismissing it returns to the tab.
- [ ] **1:1 Dark & Light Theme Parity:** Toggling Android's system Dark/Light mode switches between Dark (`#090C12` canvas / `#111622` cards) and Light (`#F8FAFC` canvas / `#FFFFFF` cards) matching `web_dashboard/` with **no** Material You wallpaper color tinting.
- [ ] **Feedback Check:** Confirm typography spacing, corner radii (`24–28dp`), frosted pill readability, and overall feel before starting Epic 2.

## Out of Scope
- Room database tables/DAOs (Epic 2).
- Real network sync or BLE functionality (Epics 3 & 5).
- Populated health charts and forms (Epics 4 & 6).
