# Architectural Design Document: Watch Health Visualization Web App (`watch-viz`)

> **Status:** Implemented v1.0  
> **Date:** 2026-11-29  
> **Companion Docs:** [`prd.md`](./prd.md) · [`technology_stack.md`](./technology_stack.md) · [`design.md`](./design.md)  
> **Parent Architecture:** [`../architectural_design.md`](../architectural_design.md)  
> **ORM Models Reused:** [`../core/src/core/db/models.py`](../core/src/core/db/models.py)

---

## 1. High-Level Architecture

`watch-viz` is a **local-only web application** structured as a decoupled Python analytics API (**FastAPI**) and a compiled TypeScript single-page app (**React + Vite + Apache ECharts**). All watch telemetry endpoints are strictly read-only (`PRAGMA query_only = ON`), while user-authored daily notes & ground-truth sleep labels (`daily_notes`) use a dedicated, isolated SQLite WAL write engine (`D-008`).

Key architectural choices:
1. **Zero Schema Duplication:** The backend directly imports `core.db.models` (SQLAlchemy 2.x) and honors the same `WATCH_DB_URL` (default `sqlite:///data/watch_health.db`).
2. **Non-Blocking Concurrent Reads & Isolated Notes Writes:** SQLite runs in WAL mode; telemetry/analytics endpoints open connections with `PRAGMA query_only = ON`, while `/api/v1/notes` uses a dedicated WAL write engine restricted to the `daily_notes` table (`D-008`), ensuring `watch-viz` can never corrupt synced watch telemetry or lock out `watchctl sync`.
3. **Server-Side Aggregation + Sync-Aware Caching:** Raw 5-minute rows (`~105,120/year`) are **never** sent over HTTP for multi-day views. SQLite aggregates directly to daily/weekly/monthly rollups, and results are cached in memory keyed by `get_sync_version_token` (covering `sync_runs`, `energy_scores_5m`, `daily_notes`, `device_configs`, and `desired_device_configs`, `D-016`) — giving `< 2 ms` cache hits and automatic invalidation the moment `watchctl sync` / `sync_server` completes or a user updates notes or watch configs.
4. **Canvas-Based Charting + Client Prefetching:** Apache ECharts (Canvas renderer) handles linked crosshairs across all 6 unified 5-min intraday charts and dense series at 60 fps without SVG DOM overhead, while TanStack Query prefetches adjacent timeframes (`1D`, `7D`, `30D`, `1Y`) in the background for `0 ms` tab switches.

```mermaid
flowchart LR
    subgraph CLI ["Companion Write Path"]
        WATCH(("HK13_XXXX<br/>BLE")) --> SYNC["watchctl sync / energy"]
        SYNC --> DB[("data/watch_health.db<br/>SQLite WAL")]
    end

    subgraph VIZ_BE ["web_dashboard/backend (FastAPI)"]
        DB -- "Read-Only WAL<br/>(query_only=ON)" --> REPO["Query & Rollup Layer<br/>(SQLAlchemy 2.x + SQLite Agg)"]
        REPO --> STATS["Trend & Correlation Engine<br/>(Baselines, Slopes, Z-Scores)"]
        STATS --> CACHE["Sync-Aware LRU Cache<br/>key=(last_sync_id, range, anchor)"]
        CACHE --> API["FastAPI REST API<br/>/api/v1/* + Static SPA"]
        API -- "Isolated WAL Write<br/>(daily_notes only)" --> DB
        API -. "Single-Flight Trigger" .-> SYNC
    end

    subgraph VIZ_FE ["web_dashboard/frontend (React + Vite + ECharts)"]
        API -- "Local JSON<br/>127.0.0.1:8765" --> TQ["TanStack Query<br/>(Cache + Window Prefetch)"]
        TQ --> UI["Views: Overview (1D/7D/30D/1Y)<br/>Trends · Notes · Device"]
        UI --> CHARTS["Apache ECharts (Canvas)<br/>6-Chart Synced 5m Timeline · Swimlanes · Heatmaps"]
    end
```

---

## 2. Repository Layout (`web_dashboard/`)

Keeping the visualization subproject cleanly isolated inside `web_dashboard/` while reusing the parent Python package (`core`):

```text
watch_apk/
├── data/watch_health.db                  # Shared SQLite WAL database
├── core/src/core/                  # Existing BLE & ORM package (imported read-only)
└── web_dashboard/
    ├── prd.md                            # Product requirements
    ├── architectural_design.md           # This document
    ├── backend/
    │   ├── pyproject.toml                # Optional standalone or root-workspace deps (fastapi, uvicorn)
    │   ├── app/
    │   │   ├── main.py                   # FastAPI app factory, CORS (localhost), static SPA mount
    │   │   ├── config.py                 # DB URL, host=127.0.0.1, port=8765, cache limits
    │   │   ├── db.py                     # Read-only SQLAlchemy engine & WAL query_only session
    │   │   ├── cache.py                  # Sync-versioned TTL/LRU cache (auto-invalidates on new sync)
    │   │   ├── schemas.py                # Pydantic v2 response contracts
    │   │   ├── queries/
    │   │   │   ├── intraday.py           # 1D queries (5m HR/Energy, 15m Activity, 30m Stress/HRV, 1h SpO2, Sleep)
    │   │   │   ├── rollups.py            # Daily, Weekly (ISO), and Monthly SQL aggregation queries
    │   │   │   └── device.py             # Device info, configs, battery curve, sync_runs, alerts
    │   │   ├── analytics/
    │   │   │   ├── metrics.py            # RHR derivation, Overnight HRV, Sleep Efficiency, Wear Coverage
    │   │   │   ├── trends.py             # Period deltas, SMA-7/30, 30D baselines, OLS slope, Z-score anomalies
    │   │   │   └── correlations.py       # Weekday/weekend split & Pearson/Spearman cross-metric pairs
    │   │   └── routers/
    │   │       ├── meta.py               # GET /api/v1/meta & lightweight GET /api/v1/version (sync version token)
    │   │       ├── dashboard.py          # GET /api/v1/dashboard/today, /dashboard/range
    │   │       ├── trends.py             # GET /api/v1/trends, /api/v1/correlations
    │   │       ├── device.py             # GET /api/v1/device/status, /device/config, /device/find
    │   │       ├── sync.py               # POST /api/v1/sync/trigger, GET /api/v1/sync/status
    │   │       ├── notes.py              # GET/PUT/DELETE /api/v1/notes (daily notes & sleep ground truth)
    │   │       ├── body.py               # GET/POST/PUT/DELETE /api/v1/body/{summary,weight,height} (D-019)
    │   │       ├── diet.py               # GET/POST/PUT/DELETE /api/v1/diet/* + barcode/AI lookup
    │   │       ├── workouts.py           # GET/POST/PUT/DELETE /api/v1/workouts/* (plans, schedule, sessions, PRs)
    │   │       ├── mobile_sync.py        # POST /api/v1/sync/mobile/push & GET /api/v1/sync/mobile/pull (D-020)
    │   │       ├── users.py              # /api/v1/users profiles, WebP avatars, device assignments & BLE scan
    │   │       └── report.py             # GET /api/v1/health-report (compact LLM intelligence report)
    │   └── tests/
    │       ├── conftest.py               # Synthetic 365-day SQLite DB fixture (~105k HR rows)
    │       ├── test_api_and_perf.py      # Contract, cache invalidation, sync trigger & latency tests
    │       ├── test_notes_api.py         # Daily notes CRUD, sleep duration math & validation tests
    │       ├── test_body_metrics_api.py  # Per-profile weight/height CRUD, BMI, deltas & report tests
    │       └── test_trends_math.py       # Baseline, slope, Z-score, correlation, wear-guard tests
    └── frontend/
        ├── package.json                  # React 19, Vite, TypeScript, Tailwind CSS, ECharts, TanStack Query
        ├── vite.config.ts                # Dev proxy -> 127.0.0.1:8765; builds to frontend/dist/
        ├── index.html                    # Zero external CDN links; local bundled fonts
        └── src/
            ├── main.tsx
            ├── api/client.ts             # Typed fetch wrapper + TanStack Query hooks + prefetchers
            ├── state/timeframe.ts        # URL-synced (?range=1d|7d|30d|1y&date=YYYY-MM-DD) state
            ├── state/preferences.ts      # localStorage goals (stepGoal, sleepTargetHours, units)
            ├── utils/sleepTimeline.ts    # 24h 5-min sleep swimlane & logged-sleep overlay mapping
            ├── components/
            │   ├── layout/               # AppShell, TopTimeframeBar, SyncStatusPill
            │   ├── kpi/                  # KpiStrip, KpiCard (value, delta badge, sparkline)
            │   ├── notes/                # DailyNoteCard (optional actual sleep, naps, tags, notes)
            │   └── charts/               # EChartBox, IntradayStack (6-chart synced), RangeViews
            └── pages/
                ├── OverviewPage.tsx      # Adaptive 1D / 7D / 30D / 1Y dashboard
                ├── TrendsPage.tsx        # Scorecards, Anomaly Watchlist, Weekday/Weekend, Correlations
                ├── BodyPage.tsx          # Per-profile dated Weight & Height logs, BMI & ECharts trends (D-019)
                ├── NotesPage.tsx         # Searchable Daily Notes & Watch vs. Actual Sleep log
                └── DevicePage.tsx        # Watch info, Battery curve, Sync audit log, Alerts
```

---

## 3. Data Access, Aggregation & Performance Architecture

### 3.1 Database Connections (`backend/app/db.py`)
- **Telemetry Read-Only Engine (`build_readonly_engine`):** Used by all analytics/dashboard/trends/device endpoints with `PRAGMA query_only = ON; PRAGMA busy_timeout = 3000; PRAGMA temp_store = MEMORY; PRAGMA cache_size = -16000;`, guaranteeing zero accidental writes to synced watch telemetry.
- **Notes Write Engine (`build_notes_write_engine`):** Dedicated SQLite WAL engine (`PRAGMA journal_mode = WAL; PRAGMA synchronous = NORMAL; PRAGMA busy_timeout = 5000;`) used exclusively by `/api/v1/notes` for the `daily_notes` table (`DailyNote`), auto-creating `daily_notes` on startup if missing (`D-008`).
- **Today Energy Score Cap & Past-Day Backfill:** Both `compute_energy_score_for_date` (`core/src/core/analytics/energy_score.py`) and `query_today_dashboard` (`queries/intraday.py`) cap today's 5-minute energy buckets at the current local time slot and prune stale future slots, preventing projected evening/night values before they happen. On subsequent syncs, `SyncEngine.run_sync` (`core/src/core/sync/engine.py`) automatically recomputes any past date that received new/updated telemetry as well as any past date with incomplete energy scores (`< 288` slots via `WatchRepository.get_incomplete_energy_dates`), ensuring late-night hours synced after midnight are always filled in.
- **Logged Sleep Precedence (`daily_notes`) & Evening Sleep Spillover:** `resolve_effective_sleep` (`core/src/core/analytics/metrics.py`) merges user-logged `actual_sleep_start` and/or `actual_sleep_end` from `daily_notes` with any missing watch boundary (supporting full or partial overrides) and takes precedence over watch-measured sleep across Today KPIs, RHR/Overnight HRV sleep windows, daily/weekly/monthly rollups, 7D/30D/1Y charts (`sleep_source="note"`), Trends, and Correlations. For 24-hour timeline continuity, `query_today_dashboard` also includes any next-day `SleepSession` whose `start_ts_utc` falls before midnight of `target_date` so overnight bedtime onset renders on the starting evening's chart while keeping KPI totals scoped to `target_date`'s own main sleep session (`D-014`).

### 3.2 Query Resolution & Payload Size Budgets

Every existing time-series table in `watch_health.db` has a composite primary key starting with `(device_mac, local_date, ...)`. Because SQLite stores primary-key B-trees in `(device_mac, local_date)` order, range scans `WHERE device_mac = :mac AND local_date BETWEEN :start AND :end` are **contiguous index range scans** with zero full-table scans!

| Timeframe | Source Query Strategy | Max Rows Returned | Est. JSON Size (gzip) | Latency Target |
| --- | --- | --- | --- | --- |
| **`1d` (Today)** | Direct PK slice on `local_date = :date` across 6 tables + `sleep_segments` | ≤ 288 HR, 96 Act, 48 Stress/HRV, 24 SpO2 | ~8 KB | `< 5 ms` |
| **`7d` (Week)** | `GROUP BY local_date` SQL rollups per table + `sleep_sessions` | 7 daily rows | ~3 KB | `< 10 ms` |
| **`30d` (Month)** | `GROUP BY local_date` SQL rollups + 30D baseline + `24h × 7d` hour-of-day SQL matrix | 30 daily rows + 168 heatmap cells | ~10 KB | `< 20 ms` |
| **`1y` (Year)** | Daily rollups for 365-day heatmap (minimal `[date, val]` tuples) + `GROUP BY strftime('%Y-W%W', local_date)` (52 weeks) or `substr(local_date, 1, 7)` (12 months) for charts | 52 weekly + 365 compact heatmap tuples | ~18 KB | `< 50 ms` |

### 3.3 Sync-Aware In-Memory Cache (`backend/app/cache.py`)
- Before serving a cached response, the backend runs a single ultra-fast `O(1)` version probe (`< 0.2 ms`):
  ```sql
  SELECT COALESCE(MAX(run_id), 0), COALESCE(MAX(finished_utc), 0) FROM sync_runs;
  ```
  combined with `COALESCE(MAX(computed_utc), 0) FROM energy_scores_5m`.
- Cache key: `(sync_version_token, device_mac, endpoint, query_params)`.
- **Result:** Repeated requests return in `< 1 ms`, and the instant a user runs `watchctl sync` or `watchctl energy`, the version token advances and stale entries are automatically bypassed without restarting the server.

---

## 4. Derived Metrics & Statistical Trend Engine (`backend/app/analytics/`)

All derived metrics and trend statistics are deterministic, auditable, and computed server-side (reusing Pandas/NumPy or pure Python math):

### 4.1 Daily Derived Health Metrics (`analytics/metrics.py`)
1. **Wear Coverage (`wear_coverage_pct`):**
   - `ROUND(100.0 * COUNT(heart_rate_5m.slot_index) / expected_slots_for_day, 1)` where `expected_slots_for_day = 288` for past days and `floor(elapsed_minutes / 5)` for today.
   - Days with `< 50%` coverage are tagged `is_complete = false` and excluded from multi-day averages/slopes by default.
2. **Resting Heart Rate (`resting_hr_bpm`):**
   - If a main `sleep_session` exists for that day: lowest 30-minute rolling mean (6 consecutive 5-min HR slots) within `[sleep.start_ts_utc, sleep.end_ts_utc]`.
   - Fallback (no sleep session recorded): 5th percentile of all `heart_rate_5m` readings for that day (requires ≥ 24 samples).
3. **Overnight HRV (`overnight_hrv_ms`):**
   - Mean of `hrv_30m.hrv_ms` overlapping the night's main `sleep_session` (fallback: slots `0..13`, i.e., `00:00–07:00`).
4. **Sleep Efficiency (`sleep_efficiency_pct`):**
   - `100.0 * (total_min - awake_min) / total_min` (when `total_min > 0`).
5. **Heart Rate Zones (`heart_rate_5m`):**
   - Using configurable max HR (default `190` BPM, or `220 - age` if set in preferences): Rest (`<50%`), Light (`50–60%`), Moderate (`60–70%`), Vigorous (`70–85%`), Peak (`≥85%`).
6. **Stress Zones (`stress_30m`):**
   - Watch-native thresholds from [`docs/feature_analysis_via_sourcecode.md`](../docs/feature_analysis_via_sourcecode.md): Relaxed (`1–29`), Normal (`30–59`), Medium (`60–79`), High (`80–100`).

### 4.2 Trend, Baseline & Anomaly Math (`analytics/trends.py`)
- **Personal 30-Day Rolling Baseline:** For each metric $m \in \{\text{RHR}, \text{HRV}, \text{Sleep}, \text{Stress}, \text{Steps}, \text{EnergyPeak}\}$, compute trailing 30-day mean $\mu_{30}$ and sample standard deviation $\sigma_{30}$ over complete days ($n \ge 5$; else `baseline = null`).
- **Period-over-Period Delta:** Compare current window $[T - W + 1, T]$ against prior window $[T - 2W + 1, T - W]$:
  - `delta_abs = mean_curr - mean_prev`
  - `delta_pct = (delta_abs / mean_prev) * 100`
  - `polarity`: `'positive' | 'negative' | 'neutral'` based on metric direction (e.g., `RHR` & `Stress` down = `'positive'`; `HRV`, `Sleep`, `Steps`, `Energy` up = `'positive'`).
- **Linear Trend Classification:** Ordinary Least Squares (OLS) slope per week/month over complete days in window. Require $n \ge 5$ days and $|t\text{-stat}|$ / relative slope threshold (e.g., `|total_change| >= 0.35 * σ`) before labeling **Improving** or **Declining**; otherwise **Stable**.
- **Z-Score Anomaly Detection:** Flag days where $z = (x - \mu_{30}) / \sigma_{30}$ satisfies $|z| \ge 1.5$ (plus compound **Recovery Strain** when $z_{\text{RHR}} \ge +1.2$ AND $z_{\text{HRV}} \le -1.2$, and **SpO2 Dip** when `min_spo2 < 95`).
- **Cross-Metric Correlations (`analytics/correlations.py`):** Compute both Pearson $r$ and Spearman $\rho$ on aligned complete day pairs (including lag-1 pairs like *Night $t$ Sleep → Day $t+1$ Energy/Stress*). Require $n \ge 7$ valid pairs to emit correlation strength (`weak < 0.3`, `moderate 0.3–0.6`, `strong ≥ 0.6`).

---

## 5. REST API Contract (`/api/v1/`)

Telemetry/analytics endpoints are strictly read-only `GET` endpoints; `/api/v1/notes` provides CRUD for user notes and `/api/v1/sync` manages single-flight BLE sync triggers:

| Endpoint | Query / Body Params | Purpose |
| --- | --- | --- |
| `GET /api/v1/meta` | — | Active device info, earliest/latest `local_date` in DB, total complete days, current `sync_version` token, last sync timestamp. |
| `GET /api/v1/version` | — | Ultra-lightweight freshness check returning only `sync_version` (from `get_sync_version_token`) and `checked_utc` for active-tab auto-refresh (`D-016`). |
| `GET /api/v1/dashboard/today` | `date=YYYY-MM-DD`, `step_goal` | Full `1D` payload: KPI cards (with 30D baseline context), 5m HR, 5m Energy (capped at current time for today), 15m Activity, 30m Stress/HRV, 1h SpO2, Sleep sessions + minute segments, point measurements, and day alerts. |
| `GET /api/v1/dashboard/range` | `range=7d\|30d\|1y`, `anchor=YYYY-MM-DD`, `include_incomplete=false` | Adaptive multi-day payload: KPI strip with period-over-period deltas, daily/weekly/monthly series, SMA-7/30 curves, personal baseline bands, sleep schedule ranges, stress zone stacks, and calendar / 24h heatmaps. |
| `GET /api/v1/trends` | `range=7d\|30d\|90d\|1y`, `anchor=YYYY-MM-DD`, `include_incomplete=false` | Period-over-period scorecard, OLS trend slopes, Z-score anomaly watchlist, and Weekday vs. Weekend comparison. |
| `GET /api/v1/correlations` | `range=30d\|90d\|1y`, `x=<metric>`, `y=<metric>`, `lag=0\|1` | Paired `(date, x, y)` scatter points, OLS regression line, Pearson $r$, Spearman $\rho$, and sample size $n$. |
| `GET /api/v1/device/status` | `days=30` | Device metadata, active `device_configs`, battery level/charging curve, recent `sync_runs` + `sync_domain_logs`, and `device_alerts`. |
| `POST /api/v1/sync/trigger` · `GET /api/v1/sync/status` | `{ "days": 7 }` (optional) | Single-flight background `watchctl sync` execution and live status polling. |
| `GET /api/v1/notes` · `GET/PUT/DELETE /api/v1/notes/{local_date}` | `q`, `start_date`, `end_date`, `limit`; optional sleep times, quality, naps, tags, notes | Search/list and upsert/delete per-day notes & ground-truth sleep windows, enriched with watch-recorded sleep comparison. |

---

## 6. Frontend Architecture & UX Engineering

### 6.1 Technology Choices
| Concern | Choice | Rationale |
| --- | --- | --- |
| **Framework & Build** | React 19 + TypeScript + Vite | Fast HMR, tiny production bundle, strict API type safety; runs via already-installed `bun` or `npm` (no host installs). |
| **Charting Library** | **Apache ECharts (`echarts`, Canvas renderer)** | Natively supports linked crosshairs (`echarts.connect()`), custom Gantt/step hypnograms, floating min–max range bars, calendar & matrix heatmaps, dataZoom, and 60 fps Canvas rendering. |
| **Data Fetching & Caching** | **TanStack Query v5** | Instant `0 ms` timeframe switching via client cache (`staleTime: 60s`), background prefetching of adjacent presets (`7d`/`30d`/`1y`) on idle, and change-aware active-tab auto-refresh via `useAutoRefresh` + `GET /api/v1/version` (`D-016`). |
| **Styling** | **Tailwind CSS v4** | Zero-runtime utility CSS, crisp dark-first health dashboard theme, clean responsive grid. |
| **Routing** | React Router | Clean routes (`/`, `/trends`, `/diet`, `/workouts`, `/body`, `/notes`, `/device`) with URL-synced `?range=&date=` state. |

### 6.2 Making Every Interaction Snappy
1. **Prefetch on Hover & Idle:** When the user opens `Today`, the frontend silently prefetches `7D` and `30D` after first paint (and prefetches `1Y` on hover over the `Year` tab). Clicking any tab renders immediately from memory.
2. **Chart Instance Reuse:** ECharts components initialize once and call `chart.setOption(nextOption, { notMerge: true, lazyUpdate: true })` on timeframe change — avoiding expensive Canvas teardown/recreation.
3. **Linked Intraday Crosshairs:** All 6 intraday charts on `Today (1D)` (**Energy Score**, **Heart Rate**, **Activity**, **Sleep Stages**, **Stress Zones & HRV**, **SpO2**) share `echarts.connect('intraday-sync')` and an identical 288-slot (`00:00`–`23:55`, 5-min) X-axis so hovering any chart aligns every other biometric metric bidirectionally (with 15m/30m/1h buckets anchored at their starting 5-min slot).
4. **Skeleton-Free Transitions:** Using TanStack Query's `placeholderData: keepPreviousData`, stepping `← Prev` / `→ Next` smoothly updates charts in place without jarring layout shifts or blank flashes.
5. **Active-Tab Change-Aware Auto-Refresh (`D-016`):** `useAutoRefresh` (`frontend/src/state/autoRefresh.ts`) polls the lightweight `GET /api/v1/version` endpoint only while the tab is visible (`document.visibilityState === "visible"`) or on `visibilitychange`/`focus` catch-up once the configured interval (`Off` / `15m` / `20m` / `30m`, default `20m`) elapses, invalidating TanStack Query caches only when `sync_version` changes or the local date rolls past midnight. `AppShell` exposes a manual refresh button and last-checked status, while `DailyNoteCard` and `WatchConfigCard` protect unsaved form drafts from being overwritten during background refetches.

### 6.3 Visual Design System (Dark-First, Color-Consistent)
Consistent semantic color palette across every chart and timeframe so the user builds instant visual muscle memory:
- **Heart Rate:** Coral / Rose (`#FB7185`)
- **HRV:** Emerald (`#34D399`)
- **Energy Score:** Cyan / Electric Blue (`#38BDF8`)
- **Steps / Activity:** Amber / Gold (`#FBBF24`)
- **SpO2:** Sky / Indigo (`#818CF8`, dip warning `<95%` in `#F43F5E`)
- **Sleep Stages:** Deep (`#3B82F6`), REM (`#A855F7`), Light (`#60A5FA`), Awake (`#F97316`), Nap (`#2DD4BF`)
- **Stress Zones:** Relaxed (`#2DD4BF`), Normal (`#60A5FA`), Medium (`#FBBF24`), High (`#F43F5E`)
- **Gaps / Unworn:** Muted hatched/broken line (`#475569`) — never drawn as zero.

---

## 7. Security, Privacy & Local Deployment

- **Loopback Only:** Uvicorn binds strictly to `127.0.0.1:8765` (never `0.0.0.0` by default).
- **Zero External Requests:** All JS, CSS, icons, and fonts are bundled locally into `web_dashboard/frontend/dist/`. A strict `Content-Security-Policy` header (`default-src 'self'; connect-src 'self'; img-src 'self' data:`) blocks accidental outbound calls.
- **Workflows:**
  - **Development:** Run FastAPI (`uv run uvicorn ... --reload`) + Vite dev server (`bun run dev` with `/api` proxy).
  - **Production (Single Command):** Build `frontend/dist/` once, then serve both API and static SPA via FastAPI (`uv run watch-viz` → opens `http://127.0.0.1:8765`).

---

## 8. Verification & Testing Strategy

1. **Backend Unit & Contract Tests (`pytest`):**
   - Test every derived metric (RHR, Overnight HRV, Sleep Efficiency, Wear Coverage) and trend calculation (SMA, 30D baseline, OLS slope, Z-score anomaly, Pearson/Spearman correlation) against hand-verified synthetic fixtures.
   - Test edge cases: empty DB, single-day DB (no prior period / no baseline), unworn 3-day gap, DST/timezone offset changes, and partial-day coverage filtering.
2. **Performance Benchmark Test (`test_performance.py`):**
   - Generate a realistic **365-day synthetic SQLite database** (~105,120 `heart_rate_5m` rows, ~35,040 `activity_15m` rows, ~17,520 `stress_30m`/`hrv_30m` rows, 365 `sleep_sessions` + ~4,000 `sleep_segments`).
   - Assert cold-cache p95 query latency meets budgets: `< 20 ms` for `1D`/`7D`/`30D` and `< 50 ms` for `1Y`.
3. **Cache Invalidation Test:**
   - Query an endpoint, insert a new `sync_runs` row + new health data via a separate SQLite connection (simulating `watchctl sync`), and assert the next API call immediately returns the updated data.
4. **Frontend Verification:**
   - TypeScript strict typecheck (`tsc --noEmit`), Vitest unit tests for timeframe state/formatters, and live browser verification against the real `data/watch_health.db` confirming zero console errors and zero external network requests.
