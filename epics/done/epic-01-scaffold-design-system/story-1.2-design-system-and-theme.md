# Story 1.2: Material 3 WatchTheme, Color Tokens & Theme Modes

**Epic:** [Epic 1 — Project Scaffold, Quality Toolchain & Design System](./README.md)  
**Status:** `Completed`

## Scope
Implement the visual design system from `android_app/ui_design.md` with 1:1 Dark and Light color parity against `web_dashboard/frontend/src/index.css`, disabling Material You wallpaper tinting (`dynamicColor = false`), adding tabular numeral typography (`tnum`), supporting `System` / `Light` / `Dark` theme modes, and building core tonal card/pill UI primitives.

## Tasks
- [x] Create `ui/theme/Color.kt` defining exact Dark and Light palettes matching `web_dashboard/frontend/src/index.css` (`bgCanvas`, `bgSurface`, `bgElevated`, `borderSubtle`, `borderFocus`, `textPrimary`, `textSecondary`, `textMuted`, `metricEnergy`, `metricHr`, `metricHrv`, `metricSteps`, `metricSpo2`, `metricSpo2Dip`, sleep stages `Deep/REM/Light/Awake/Nap`, stress zones `Relaxed/Normal/Medium/High`).
- [x] Create `ui/theme/Theme.kt` exposing `WatchTheme(themeMode: ThemeMode, content: ...)` via `CompositionLocalProvider(LocalWatchColors provides ...)` with `dynamicColor = false` and proper edge-to-edge system bar icon contrast (`WindowInsetsControllerCompat`).
- [x] Create `ui/theme/Type.kt` with clean sans-serif display/body/label hierarchy (`40–48sp` hero metrics, `24–28sp` card values, `12sp` quiet labels) and a `TabularNumeral` text style helper (`fontFeatureSettings = "tnum"`).
- [x] Create reusable stateless primitives in `ui/components/`:
  - `WatchCard` (tonal surface, `24dp` corner radius, subtle `1dp` hairline / light ambient elevation).
  - `MetricPill` & `SectionHeader`.
  - `EmptyMetricValue` (renders `—` instead of fake `0` values).
- [x] Add unit tests verifying Dark/Light token mapping and `ThemeMode` resolution (`System`, `Light`, `Dark`).

## Acceptance Criteria
- No feature screen needs raw hex color literals; all semantic tokens come from `WatchTheme.colors.*`.
- Switching between `System`, `Light`, and `Dark` updates surfaces, status/nav bar icon contrast, and metric accents cleanly.
- `ktlintCheck` (including Compose rules), `detekt`, and `testDebugUnitTest` pass.

## Evidence & Artifacts
- [`artifacts/story-1.2-theme-unit-tests.xml`](./artifacts/story-1.2-theme-unit-tests.xml) — JUnit 5 `WatchThemeTest` results (`5/5` passed, verifying Dark/Light `index.css` hex tokens, `dynamicColor = false`, and `ThemeMode` resolution).
