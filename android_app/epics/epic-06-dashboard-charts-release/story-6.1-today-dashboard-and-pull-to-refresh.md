# Story 6.1: Today Dashboard (Empty & Populated States) & Pull-to-Refresh

**Epic:** [Epic 6 — Today Dashboard, Interactive Charts & v1.0 Release](./README.md)  
**Status:** `Completed`

## Scope
Implement the `Today` tab (`ui_design.md` Sections 4.1, 5.1, 5.2, and 7.2) backed reactively by Room `Flow<T>`, including the Date Stepper, Empty State (zero fabricated metrics + Getting Started cards), Populated KPI cards (Energy Score radial arc + glow + sparkline, Sleep proportional bar with `daily_notes` ground-truth override precedence, 2×2 vitals grid, Body snapshot, Today's Note preview), offline queued strip, and Home/Away pull-to-refresh orchestration.

## Tasks
- [ ] Implement `TodayViewModel` aggregating Room `Flow` streams for the selected `localDate`:
  - Compute/overlay live KPIs from raw intraday Room tables (`heart_rate_5m`, `activity_15m`, `daily_activity_summary`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `sleep_sessions`, `energy_scores_5m`) and fall back to `DailyRollupEntity` when intraday rows are absent/pruned — guaranteeing away-from-home offline BLE syncs appear immediately before server reconnect. For daily steps, prioritize `DailyActivitySummaryEntity` (present on local away-BLE days) → `DailyRollupEntity.steps` (authoritative on server-pulled days, since `daily_activity_summary` is push-only) → sum of `Activity15mEntity`.
  - Resolve effective sleep using `daily_notes` ground-truth override precedence (`D-014`) while preserving watch stage breakdowns when available.
  - Compute Resting HR (mirroring `core`'s sleep-window HR / lowest 5m HR definition when computing locally before server rollup), HR min/max, Steps + goal progress % (using `PreferencesRepository.dailyStepsGoal`, default `10_000`), SpO2 avg (hourly `(min_spo2 + max_spo2) / 2` midpoints matching `web_dashboard`) & min, latest HRV + Stress zone label (`Relaxed`/`Normal`/`Medium`/`High` via shared `domain/` threshold mapper), Energy Score current/peak + recovery label + 5m series, latest Body Weight + BMI + 30d delta, and Today's Note preview.
  - Detect true empty state (no telemetry and no logs for the day/profile).
- [ ] Build **Empty State (`ui_design.md` 4.1):**
  - "Ready when you are, <Name>" hero card with `[ + Log Weight ]` and `[ + Note ]` quick actions.
  - Getting Started cards: `Pair a Watch (Optional)`, `Connect Home Server` (hidden if already connected), and `Track Body & Sleep Notes`.
- [ ] Build **Populated Dashboard (`ui_design.md` 5.1 & 5.2):**
  - Offline/Away banner strip when offline with pending edits (`✈ Offline · Phone BLE Active · N local changes queued`).
  - Date stepper (`‹ Today, Dec 5 ›`).
  - **Energy Score Hero (un-boxed with subtle Sky `#38BDF8` radial glow):** Custom Compose `Canvas` radial arc + tabular numeral score + Peak badge + 24h mini sparkline.
  - **Sleep Card:** Total duration, `★<1–5>` badge when ground-truth note logged, bedtime→wake timeline, proportional Deep/REM/Light/Awake bar (`--sleep-*` tokens), Deep & REM sub-totals.
  - **2×2 Vitals Grid:** Resting HR (`--metric-hr`), Steps (`--metric-steps`), SpO2 (`--metric-spo2`), HRV / Stress (`--metric-hrv` / `--stress-*`); missing individual metrics display `—` rather than fake zeros.
  - **Body Snapshot Card:** Latest weight (unit-aware), BMI, 30d delta, and `[ + Log ]` shortcut.
  - **Today's Note Card:** Tag pills, snippet preview, and `[Edit]` shortcut to `Logs → Daily Notes`.
  - Tap handlers on every KPI card navigating to the corresponding Level-2 `MetricDetail` route.
- [ ] Wire Material 3 `PullToRefreshBox` to Home/Away sync orchestration:
  - **Away / Standalone:** Connect to `HK13_XXXX` via `WatchBleManager.syncWatch()`, save to Room, then push/pull with server if VPN is reachable.
  - **At Home:** Call `SyncCoordinator.syncNow()` directly (avoiding BLE contention with `sync_server`).
  - Update top status pill live (`Syncing watch via BLE…` → `Syncing server…` → `Synced just now`).
- [ ] Add `TodayViewModel` unit tests and Robolectric Compose UI tests verifying Empty State (zero fake zeros), Populated State, offline pending strip, and `daily_notes` sleep override badge.

## Acceptance Criteria
- Switching dates updates all cards instantaneously from Room with zero network latency.
- Empty State never renders fabricated `0 bpm`, `0%`, or `0` Energy Score values.
- All unit and Compose UI tests pass.

## Evidence & Artifacts
- `DaySummaryBuilderTest` (7/7 passed): [`story-6.1-day-summary-tests.xml`](./artifacts/story-6.1-day-summary-tests.xml)
- `TodayViewModelTest` (7/7 passed): [`story-6.1-today-viewmodel-tests.xml`](./artifacts/story-6.1-today-viewmodel-tests.xml)
- `TodayScreenUiTest` (5/5 passed): [`story-6.1-today-ui-tests.xml`](./artifacts/story-6.1-today-ui-tests.xml)
- Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`, 129/129 passed): [`story-6.1-6.2-gradle-verification-gate.txt`](./artifacts/story-6.1-6.2-gradle-verification-gate.txt)
