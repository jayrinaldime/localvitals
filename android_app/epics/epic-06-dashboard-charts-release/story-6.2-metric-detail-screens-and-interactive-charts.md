# Story 6.2: Level-2 Metric Detail Screens & Touch-Scrub Charts

**Epic:** [Epic 6 — Today Dashboard, Interactive Charts & v1.0 Release](./README.md)  
**Status:** `Completed`

## Scope
Build all 7 Level-2 interactive Metric Detail screens (`ui_design.md` Section 6) using **Vico (`vico-compose-m3`)** and **Compose `Canvas`**, with `1D` / `7D` / `30D` (and `30D`/`90D`/`1Y` for Body Weight) range chips and finger-drag scrubbing that updates a fixed top readout pill so the user's finger never occludes values.

## Tasks
- [ ] Build shared `MetricDetailScaffold`:
  - Top bar with back navigation, metric title, and active date/range subtitle.
  - Range selector chips (`1D`, `7D`, `30D`; or `30D`, `90D`, `1Y` for Body Weight).
  - Fixed top **Scrub Readout Pill** (`tnum` value + timestamp/date + summary subtitle) that updates smoothly during finger-drag scrubbing and resets to period summary on release.
- [ ] Implement each Metric Detail chart matching `ui_design.md` Section 6.1:
  1. **Energy Score:** Full 24h 5m area curve (`1D`, Vico) / daily peak & avg bars (`7D`/`30D`, Vico — computing daily `avg` from `EnergyScore5mEntity` since `DailyRollupEntity` only carries `energy_peak`/`energy_min`/`energy_end`, falling back to `energy_peak` + `energy_end` if intraday rows are absent).
  2. **Sleep:** Full 1D stage hypnogram blocks (`Deep`/`REM`/`Light`/`Awake`/`Nap` via Compose `Canvas`) + midnight-crossing projection / stacked daily stage bars (`7D`/`30D`, Vico).
  3. **Heart Rate:** Full 24h 5m line + dashed Resting HR baseline (`1D`, Vico) / daily min–avg–max range (`7D`/`30D`).
  4. **Steps:** 15m/hourly bar chart (`1D`, Vico) / daily bars with dashed `dailyStepsGoal` line (`7D`/`30D`, Vico), overlaying local `DailyActivitySummaryEntity`/`Activity15mEntity` on top of `DailyRollupEntity` for offline away-from-home BLE days.
  5. **Stress & HRV:** Two clean stacked panels (avoids cramped dual-axis on ~390dp phone width) using `--stress-*` and `--metric-hrv` tokens.
  6. **SpO2:** Hourly min–max range bars + dip threshold dashed line (`--metric-spo2` / `--metric-spo2-dip` via Compose `Canvas`); compute `7D`/`30D` daily avg from `Spo2HourlyEntity` midpoints (falling back to `DailyRollupEntity.spo2Min`/`spo2Max` if intraday rows are pruned).
  7. **Body Weight & BMI:** Full unit-aware weight & BMI trend line with entry markers (`30D`/`90D`/`1Y`, Vico).
- [ ] Add summary stat cards below each chart (e.g., Resting HR / Avg HR / Min–Max; Deep / REM / Light / Awake totals; BMI / 30d Delta).
- [ ] Add unit tests for range aggregation / rollup mapping (`1D`/`7D`/`30D`/`1Y`) and Compose UI tests verifying range switching and empty-range handling.

## Acceptance Criteria
- All 7 metric detail screens render smoothly at 60/120fps in both Dark and Light themes using `WatchTheme.colors.*` tokens.
- Dragging a finger across any chart updates the fixed top readout pill without jitter (`tnum`).
- Missing data gaps render cleanly without fabricating zero values.

## Evidence & Artifacts
- `MetricChartBuilderTest` (12/12 passed): [`story-6.2-metric-chart-builder-tests.xml`](./artifacts/story-6.2-metric-chart-builder-tests.xml)
- `MetricDetailScreenUiTest` (3/3 passed): [`story-6.2-metric-detail-ui-tests.xml`](./artifacts/story-6.2-metric-detail-ui-tests.xml)
- Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`, 129/129 passed): [`story-6.1-6.2-gradle-verification-gate.txt`](./artifacts/story-6.1-6.2-gradle-verification-gate.txt)
