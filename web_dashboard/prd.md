# Product Requirements Document (PRD): Watch Health Visualization Web App (`watch-viz`)

> **Status:** Implemented v1.0  
> **Date:** 2026-11-29  
> **Parent Project:** [`watch-ble-tools`](../prd.md) (`HK13_XXXX` local-first BLE companion)  
> **Data Source:** Local SQLite / SQLAlchemy database ([`data/watch_health.db`](../data/watch_health.db), schema in [`core/src/core/db/models.py`](../core/src/core/db/models.py))  
> **Companion Docs:** [`architectural_design.md`](./architectural_design.md) · [`technology_stack.md`](./technology_stack.md) · [`design.md`](./design.md)

---

## 1. Problem Statement & Vision

`watch-ble-tools` (`watchctl`) reliably pulls genuine biometric and activity data from the `HK13_XXXX` smartwatch into a local, zero-telemetry SQLite database (`data/watch_health.db`) with strict deduplication. However, inspecting multi-day patterns, sleep architecture, recovery dynamics, and long-term health trajectories through CLI JSON/table dumps is slow and obscures relationships across metrics.

**Vision:** Build a **snappy, 100% offline, local-first web application** (`web_dashboard/`) that transforms raw watch telemetry into clear, actionable health visualizations across relative timeframes (**Today**, **Week**, **Month**, **Year**) and surfaces **transparent, statistically grounded trends** — with zero cloud calls, zero external CDNs, and zero fabricated metrics.

---

## 2. Core Principles

1. **Snappy by Design:** Switching between `Today`, `7D`, `30D`, and `1Y` must feel instantaneous (`< 50 ms` server response, `0 ms` on cached/prefetched switches, 60 fps chart hover/zoom).
2. **Signal Over Noise (Honest Metrics Only):** Visualize only genuine `HK13_XXXX` sensor data and transparent host-computed derivations (Resting HR, Overnight HRV, Energy Score, Sleep Efficiency). Never display fabricated metrics (no One-Key fake SpO2/Fatigue, no unsupported BP/ECG/GPS/Temp cards).
3. **Context Before Raw Numbers:** A single number like `HRV: 48 ms` or `RHR: 61 bpm` means little in isolation. Always pair metrics with **personal baselines**, **period-over-period deltas**, and **wear-time completeness**.
4. **Adaptive Resolution:** Match visual granularity to the timeframe — high-resolution intraday curves for `Today`, daily patterns for `Week`, rolling baselines & heatmaps for `Month`, and weekly/monthly trajectories for `Year`.
5. **100% Local & Private:** Runs on `127.0.0.1`, reads the local SQLite database in read-only WAL mode (never blocking `watchctl sync`), and loads zero external assets or analytics.

---

## 3. Most Useful Watch Data — Prioritized Metric Framework

Based on the verified `HK13_XXXX` hardware capabilities ([`docs/watch_capability_investigation.md`](../docs/watch_capability_investigation.md)) and live database schema ([`core/src/core/db/models.py`](../core/src/core/db/models.py)), metrics are organized into three tiers by daily decision value:

### Tier 1 — Readiness & Recovery (Highest Daily Value)
| Metric | Source Table(s) | Granularity | Derived / Highlighted Insights |
| --- | --- | --- | --- |
| **Energy Score (Body Battery)** | `energy_scores_5m` | 5-min (288/day) | Current score, morning wake peak, daily low, overnight recharge gain (`+Δ`), daytime drain (`-Δ`), and top `driver` attribution. |
| **Sleep Architecture & Naps** | `sleep_sessions`, `sleep_segments` | Session + minute-level stage blocks | Total sleep duration, stage mix (`Deep`, `Light`, `REM`, `Awake`), **Sleep Efficiency** (`(total - awake) / total`), bedtime/wake-time regularity, and daytime naps (`is_nap=1`). |
| **Resting Heart Rate (RHR) & HR** | `heart_rate_5m` | 5-min (288/day) | **Derived RHR** (lowest rolling 30-min mean during sleep / 5th percentile overnight), daily min/avg/max BPM, and time in HR zones (`Rest`, `Light`, `Moderate`, `Vigorous`, `Peak`). |
| **Heart Rate Variability (HRV)** | `hrv_30m` | 30-min (48/day) | **Overnight/Nocturnal Avg HRV** (RMSSD ms — primary recovery marker), full-day avg, and position relative to personal 30-day baseline band ($\mu \pm 1\sigma$). |

### Tier 2 — Daily Activity & Autonomic Load
| Metric | Source Table(s) | Granularity | Derived / Highlighted Insights |
| --- | --- | --- | --- |
| **Steps, Calories, Distance & Active Time** | `activity_15m`, `daily_activity_summary` | 15-min (96/day) + daily totals | Intraday movement distribution, daily total vs. configurable step goal (default `8,000`), walking vs. `running_steps` split, active minutes, and longest sedentary block. |
| **Stress (`Pressure`)** | `stress_30m` | 30-min (48/day) | Daily avg & peak stress (`1–100`), plus time-in-zone breakdown using watch thresholds: **Relaxed** (`<30`), **Normal** (`30–59`), **Medium** (`60–79`), **High** (`≥80`). |

### Tier 3 — Oxygenation, On-Demand Checks & Device Health
| Metric | Source Table(s) | Granularity | Derived / Highlighted Insights |
| --- | --- | --- | --- |
| **Blood Oxygen (SpO2)** | `spo2_hourly`, `point_measurements` | Hourly `(min, max)` + manual | Hourly min–max range bars with a `95%` clinical reference line; flags overnight dips `<95%` or `<90%`. |
| **Manual / Live Measurements** | `point_measurements` | Point-in-time | Distinct pin/diamond markers (`source='live_ble'`, `'manual_history'`, `'push_alert'`) overlaid on continuous charts. |
| **Device Health & Wear Coverage** | `devices`, `battery_readings`, `device_alerts`, `sync_runs`, `device_configs` | Event / sync-level | Last sync time & status, current battery % & charging state, estimated battery drain curve, elevated HR / low-battery alerts, and **Daily Wear Coverage %** (active HR slots / 288) so unworn days are clearly flagged. |

### Explicitly Excluded (Not Supported / Fabricated)
- One-Key Measurement fabricated SpO2 & Fatigue (`0x69(5)`).
- Blood Pressure, Blood Sugar, ECG, Body Temperature, Built-in GPS maps, and Automatic Workout Recognition (`HK13_XXXX` hardware lacks these).

---

## 4. Relative Time Navigation & Adaptive Views

### 4.1 Timeframe Controls
A persistent top bar lets the user switch timeframes with a single click or keyboard shortcut (`1`, `2`, `3`, `4`):

| Preset | Label | Relative Window | Stepping (`←` / `→`) | Chart Granularity |
| --- | --- | --- | --- | --- |
| `1d` | **Today** | Selected local day (`00:00–23:59`) | ±1 day | Raw slots (`5m` HR/Energy, `15m` Activity, `30m` Stress/HRV, `1h` SpO2, minute Sleep segments) |
| `7d` | **Week** | Trailing 7 days ending on anchor date | ±7 days | Daily aggregates + bedtime/wake range |
| `30d` | **Month** | Trailing 30 days ending on anchor date | ±30 days | Daily aggregates + 7-day rolling mean + baseline bands + calendar/hour heatmaps |
| `1y` | **Year** | Trailing 365 days ending on anchor date | ±1 year (or ±1 month) | Weekly (52 ISO weeks) or Monthly (12 months) rollups + min/max envelopes + 365-day heatmap |

- **Jump to Today** button appears whenever the anchor date is not today.
- **URL-Synced State:** `?range=30d&date=2026-11-29` so browser back/forward and bookmarks work naturally.
- **Drill-Down Navigation:** Clicking any bar/day in `Week`, `Month`, or `Year` heatmaps drills directly into that day's `Today (1D)` intraday view (or into that month from `Year`).

---

## 5. Visualization & Page Design

### 5.1 Primary View: Health Overview (Adaptive by Timeframe)

#### A. KPI Summary Strip (Always Visible at Top)
6 compact, scannable cards adapting to the active timeframe (`1D` shows today's value vs. 30D baseline; `7D/30D/1Y` shows period average/total + period-over-period `%` / absolute delta + mini sparkline):
1. **Energy Score** (current or avg daily peak)
2. **Sleep** (duration + efficiency %)
3. **Steps** (total or daily avg + goal progress ring/bar)
4. **Resting HR** (BPM + daily min/max range)
5. **HRV** (overnight avg ms + baseline status badge: *Optimal / Normal / Strained*)
6. **Stress & SpO2** (avg stress zone + lowest SpO2 %)

#### B. `Today (1D)` — Synchronized Intraday Workspace
- **Linked Crosshair Stack (All 6 Charts Unified on 5-min `00:00–23:55` Axis):** Hovering any timestamp moves a synchronized vertical cursor across all 6 intraday charts simultaneously (coarser 15m/30m/1h buckets anchor at their starting 5-min slot and display their enclosing interval on hover):
  1. **Energy Score (`5m`)**: Gradient area chart (`1–100`) contrasting overnight recharge vs. daytime drain; capped at the current local 5-minute slot for today (never projecting into future hours).
  2. **Heart Rate (`5m`)**: Smooth line + dashed Resting HR line, with min/avg/max summary stats.
  3. **Activity (`15m`)**: Bar chart of steps (toggleable to calories/distance), aligned to starting 5-min slots (`slot × 3`).
  4. **Sleep Stages (`5m`)**: Horizontal 4-lane swimlane hypnogram (`Awake`, `REM`, `Light`, `Deep`, plus teal `Nap` pills) with stage durations in the legend, dashed overlays for user-logged actual sleep/nap windows from Daily Notes, and rich hover tooltips showing stage, segment span/duration, and aligned HR, SpO2, HRV, Stress, and Energy.
  5. **Stress (`30m`) & HRV (`30m`)**: Stress bars color-coded by zone (`<30` teal, `30–59` blue, `60–79` amber, `≥80` red) paired with HRV line overlay, aligned to starting 5-min slots (`slot × 6`).
  6. **Blood Oxygen / SpO2 (`1h`)**: Floating vertical range bars (`min_spo2` to `max_spo2`) with a horizontal `95%` threshold line, aligned to starting 5-min slots (`hour × 12`).
- **Right Context & Notes Column:**
  - **Heart Rate Zones & Context** (top): At-a-glance 5-zone HR distribution bars and any day alerts.
  - **Daily Notes & Sleep Log** (below): Optional per-day journaling and ground-truth sleep clarification (actual bedtime/wake time, sleep quality `1–5`, optional naps, context tags, and free-form notes) saved to `daily_notes` in SQLite for future multi-sensor (HR + SpO2) sleep calibration.
- **Dedicated Notes Log (`/notes`):** Searchable history of all logged days comparing **Actual vs. Watch** sleep side-by-side with one-click navigation to any day's intraday charts.
- **Body Weight & Height (`/body`, `D-019`):** Per-profile dated tracking for manual body weight (`kg`/`lb`, optional body fat %) and height (`cm`/`ft'in"`), featuring KPI summary cards (latest weight + 30-day delta, latest height + total change, computed BMI + WHO category badge), interactive Weight Trend (raw + 7D rolling average) and Height History ECharts charts, and quick-add / inline edit & delete history lists. Profile settings also support birth year (age) and sex for contextualized health insights.
- **Diet & Calorie Tracking (`/diet`, Epics 8–11 & 17):** `Today | 7D | 30D | 90D` calorie & macro analytics, 5 goal-mode alert polarities, `0%`/`50%` watch burn eat-back toggle, Weekly Adaptive TDEE, `+250ml` hydration bar, `Copy Yesterday`, searchable Food Library & Saved Combos, `Show Meals` 24h timeline meal marker pins, and logged meal photo thumbnails (`+N`), Google Maps links, and Photo Viewer modal with **Delete Photo**.
- **Gym & Workouts (`/workouts`, Epics 12–15):** 8-week muscle/sub-muscle working-set volume charts, per-exercise PRs & 1RM progression, session detail drawer (5s watch HR trace + per-set table), draft-protected Mon–Sun split & date-override builder, Exercise Catalog CRUD, and 24h timeline shaded workout bands + 5s HR peak overlay.

#### C. `Week (7D)` — Daily Patterns & Consistency
- **Activity Bars:** Daily steps bar chart with dashed goal line + toggle for calories/distance/active minutes.
- **Sleep Duration & Schedule Consistency:**
  - Stacked bar chart of Deep / Light / REM / Awake hours per night.
  - **Circadian Regularity Chart:** Floating range bars from bedtime to wake time across the 7 days (immediately reveals late nights / irregular wake times).
- **HR Range & Recovery:** Daily min–avg–max HR range chart alongside daily Overnight HRV plotted over the personal 30-day baseline band.
- **Stress Zone Distribution:** 100% stacked daily bars showing proportion of day spent Relaxed / Normal / Medium / High.
- **SpO2 Range:** Daily min–max SpO2 range bars highlighting any sub-95% dips.

#### D. `Month (30D)` — Baselines, Rhythm & Habits
- **Trend + Baseline Charts:** Daily points overlaid with a **7-day rolling average (SMA-7)** and shaded **personal baseline band ($\mu_{30} \pm 1\sigma_{30}$)** for RHR, HRV, Sleep, Steps, and Stress.
- **Calendar Heatmap:** 30-day calendar grid switchable by metric (Steps, Sleep Duration, Energy Peak, Avg Stress).
- **Time-of-Day Rhythm Heatmap (`24h × Day-of-Week`):** Reveals recurring daily patterns (e.g., afternoon stress peaks, morning step bursts, nocturnal HR lows).

#### E. `Year (1Y)` — Long-Term Trajectory & Seasonality
- **Multi-Resolution Trajectory Charts:** Weekly (52-point) or Monthly (12-point) average lines with shaded min–max range envelopes and 4-week rolling trendline for RHR, HRV, Sleep, Steps, and Stress.
- **365-Day Contribution Heatmap:** Full-year daily grid (GitHub-style) color-coded by selected metric (Steps, Sleep, Energy, Wear Coverage).
- **Monthly Summary Table:** Compact sortable table comparing each month's avg Steps, Sleep, RHR, HRV, Stress, Min SpO2, and Wear Days.

---

### 5.2 Dedicated View: Trends & Insights (`/trends`)
Designed specifically to answer *"Am I improving, what changed, and what correlates with my recovery?"*:

1. **Period-over-Period Comparison Scorecard:**
   - Compares current window (`7D`, `30D`, `90D`, `1Y`) against the immediately preceding window of equal length.
   - Displays absolute delta, percentage change, linear trend slope + direction badge (**Improving**, **Stable**, **Declining**), with direction-aware coloring (lower RHR/Stress = green; higher HRV/Sleep/Steps = green).
2. **Recovery & Anomaly Watchlist:**
   - Automatically flags notable physiological deviations using personal Z-scores ($|z| \ge 1.5$ vs. trailing 30D baseline):
     - *Recovery Strain:* Elevated RHR + suppressed HRV on the same day.
     - *Sleep Debt:* 3+ consecutive nights below personal sleep target.
     - *SpO2 Dip Alert:* Hourly `min_spo2 < 95%` (or `< 90%` high-severity).
3. **Weekday vs. Weekend Comparison:**
   - Side-by-side grouped comparison (Mon–Fri vs. Sat–Sun) for Sleep Duration, Bedtime/Wake Time, Steps, Stress, and HRV — quantifying "social jetlag" and weekend activity/recovery shifts.
4. **Cross-Metric Correlation Explorer:**
   - Interactive scatter plot with regression line and Pearson $r$ / Spearman $\rho$ coefficient for curated high-value pairs (plus custom X/Y picker):
     - Sleep Duration (or Deep Sleep %) → Next-Day Energy Peak
     - Overnight HRV → Next-Day Avg Stress
     - Daily Steps → Same-Night Deep Sleep
     - Bedtime Hour → Sleep Efficiency
   - Clearly displays sample size ($n$ days) and gracefully shows *"Collect at least 7 complete days to unlock correlation analysis"* when history is still small.
5. **Wear-Time Completeness Guard:**
   - Defaults to excluding low-coverage days (`< 50%` HR wear coverage) from averages, baselines, and slopes so unworn watch days never corrupt trends, with a visible toggle (`Include partial days`).

---

### 5.3 Utility View: Device & Sync Status (`/device`)
- Watch metadata (`HK13_XXXX`, MAC, Firmware, Hardware, active sensor intervals from `device_configs`).
- Battery history curve (`battery_readings`) with charging markers and estimated days-per-charge.
- Recent `sync_runs` & `sync_domain_logs` audit table (verifying zero duplicates, last sync time, any partial syncs) and `device_alerts` log.

---

## 6. Functional Requirements

- **FR-1 (Relative Timeframes):** Support `Today (1D)`, `Week (7D)`, `Month (30D)`, and `Year (1Y)` with `←` / `→` window stepping, date picker, and "Today" reset.
- **FR-2 (Synchronized Intraday Charts):** Render 5-min HR, 5-min Energy Score, 15-min Activity, 30-min Stress/HRV, hourly SpO2, and minute-level Sleep Hypnogram with linked hover crosshairs.
- **FR-3 (Multi-Day & Yearly Rollups):** Server-side daily, weekly, and monthly aggregations with rolling moving averages (SMA-7 / SMA-30) and personal baseline bands ($\mu \pm 1\sigma$).
- **FR-4 (Trend Analytics):** Compute period-over-period deltas, OLS trend slopes, Z-score anomaly flags, weekday vs. weekend splits, and cross-metric correlations with wear-time filtering.
- **FR-5 (Empty & Sparse Data Handling):** Work gracefully from Day 1 (when only 1–2 days exist in SQLite) through 1+ years of data, clearly distinguishing "not worn / no data" gaps from `0` values.
- **FR-6 (Configurable Targets & Preferences):** Allow user-adjustable local preferences (stored in `localStorage`) for Daily Step Goal (default `8,000`), Sleep Target (default `7.5h`), unit display (`km`/`mi`), and Auto-Refresh interval (`Off` / `15m` / `20m` / `30m`, default `20m`).
- **FR-7 (Read-Only Non-Blocking DB Access):** Read `data/watch_health.db` safely in WAL mode while `watchctl sync` runs independently, and automatically reflect newly synced data on refresh (no server restart required).
- **FR-8 (Active-Tab Change-Aware Auto-Refresh, `D-016`):** Automatically check `GET /api/v1/version` while the tab is visible (or upon returning via `visibilitychange`/`focus` after the configured interval elapses), invalidating and refetching dashboard queries only when `sync_version` changes or the local calendar date rolls past midnight, while providing a manual refresh trigger + last-checked indicator and preserving unsaved form drafts on `/notes` and `/device`.

---

## 7. Non-Functional Requirements & Performance Budgets

| Category | Target |
| --- | --- |
| **Initial Page Load (FCP)** | `< 300 ms` on localhost |
| **API Latency (p95)** | `< 20 ms` for `1D` / `7D` / `30D`; `< 50 ms` for `1Y` (tested on 365 days / ~105k HR rows) |
| **Timeframe Switch UX** | `0 ms` perceived latency for prefetched/cached windows; `< 80 ms` cold switch |
| **Chart Interaction** | Smooth `60 fps` crosshair tracking, tooltip rendering, and zoom/pan via Canvas rendering |
| **Privacy & Offline** | Zero outbound network requests (no Google Fonts, no CDNs, no telemetry); bound strictly to `127.0.0.1` |
| **DB Portability** | Uses existing SQLAlchemy 2.x ORM models (`core.db.models`), honoring `WATCH_DB_URL` |
| **Host Cleanliness** | Zero `brew install` or system packages; uses existing `uv` (Python) and `bun`/`npm` (frontend) |

---

## 8. Non-Goals (Out of Scope for v1)

- **Cloud hosting, multi-user auth, or remote internet exposure** (strictly personal localhost tool).
- **Direct BLE watch control from the browser** (syncing, live measurements, and sensor config remain in `watchctl` CLI for v1; a "Trigger Sync" button calling `watchctl` may be considered in v2).
- **Medical diagnosis or black-box AI health advice** (present statistical trends and personal baselines transparently, not clinical claims).
- **Editing or mutating watch health records** (the web app is strictly read-only on `watch_health.db`).

---

## 9. Phased Delivery Roadmap

| Phase | Scope | Exit Criteria |
| --- | --- | --- |
| **Phase 1: Backend Read API & Rollup Engine** | FastAPI server reusing `core.db.models`, read-only WAL session, sync-aware cache, endpoints for `1D`, `7D`, `30D`, `1Y`, and `/device`. | All endpoints return validated JSON in `< 50 ms` against a 365-day synthetic benchmark DB; pytest suite passes. |
| **Phase 2: Core Frontend & Relative Time Views** | React + Vite + TypeScript + Tailwind + ECharts SPA; KPI strip, `Today (1D)` synchronized intraday stack + Sleep Hypnogram, `Week (7D)`, `Month (30D)`, and `Year (1Y)` views with instant prefetching. | Smooth 60 fps charts across all 4 timeframes; drill-down from Year/Month/Week → Day works; zero external network requests. |
| **Phase 3: Trends & Insights Engine** | `/trends` page with period-over-period scorecards, personal 30D baseline bands, Z-score anomaly watchlist, weekday vs. weekend split, correlation explorer, and wear-coverage filter. | Accurate statistical math verified by unit tests; sparse-data empty states handled cleanly. |
| **Phase 4: Device Status & Production Packaging** | `/device` page (battery curve, sync audit log, alerts), single-command production serving (`uv run watch-viz`), and polish (keyboard shortcuts, responsive layout, print/PNG chart export). | Single command serves built UI + API locally on `http://127.0.0.1:8765`; all automated tests and latency budgets pass. |
