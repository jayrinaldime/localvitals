# Visual & UX Design Specification: LocalVitals Web Dashboard (`web_dashboard`)

> **Status:** Implemented (Multi-Device & Adaptive 1m/5m Intraday)  
> **Date:** 2026-12-30  
> **Companion Docs:** [`prd.md`](./prd.md) · [`architectural_design.md`](./architectural_design.md) · [`technology_stack.md`](./technology_stack.md)

---

## 1. Visual Aesthetic & Design Philosophy

**Theme: "Calm Clinical Precision"** — inspired by the clarity of Apple Health, the recovery-first hierarchy of Oura/Whoop, and the crispness of Linear.

- **Dark-First Canvas:** Deep obsidian/slate surfaces reduce eye strain during morning/night check-ins and let colored biometric series pop effortlessly without neon glare. *(An optional Light Mode token set is defined in §2.1.)*
- **High Data-Ink Ratio:** No 3D gauges, heavy drop shadows, or decorative chrome. Subtle `1px` hairline borders separate cards; whitespace and typography create hierarchy.
- **Tabular Numerals Everywhere:** All KPIs, axes, tooltips, and tables use `font-variant-numeric: tabular-nums` so numbers never shift horizontally when scrubbing charts.
- **Honest Visual Encoding:** Unworn watch gaps are always shown as broken/hatched intervals — never interpolated or dropped to `0`.

---

## 2. Design Tokens (Colors, Typography, Spacing)

### 2.1 Surface & Text Palette

| Token | Dark Mode (Default) | Light Mode (Optional) | Usage |
| --- | --- | --- | --- |
| `--bg-canvas` | `#090C12` | `#F8FAFC` | Page background |
| `--bg-surface` | `#111622` | `#FFFFFF` | Primary cards & chart panels |
| `--bg-elevated` | `#182032` | `#F1F5F9` | Hover states, popovers, tooltips |
| `--border-subtle` | `rgba(255, 255, 255, 0.07)` | `rgba(15, 23, 42, 0.08)` | Card & table hairlines |
| `--border-focus` | `rgba(56, 189, 248, 0.45)` | `rgba(2, 132, 199, 0.45)` | Active pill / keyboard focus ring |
| `--text-primary` | `#F1F5F9` | `#0F172A` | Hero KPIs, card titles |
| `--text-secondary` | `#94A3B8` | `#475569` | Labels, subtitles, axis text |
| `--text-muted` | `#64748B` | `#94A3B8` | Timestamps, secondary metadata |

### 2.2 Semantic Health Metric Palette (Consistent Across Every View)

Using one fixed color per physiological domain builds instant visual muscle memory across `Today`, `7D`, `30D`, `1Y`, and `Trends`:

| Domain | Primary Hex | Soft Fill / Band | Semantics |
| --- | --- | --- | --- |
| **Energy Score** | `#38BDF8` (Sky Cyan) | `rgba(56, 189, 248, 0.16)` | Readiness / Body Battery (`1–100`) |
| **Heart Rate** | `#FB7185` (Coral Rose) | `rgba(251, 113, 133, 0.14)` | BPM line, RHR dashed baseline, high-HR alert pin (`#F43F5E`) |
| **HRV (RMSSD)** | `#34D399` (Emerald) | `rgba(52, 211, 153, 0.14)` | Recovery curve & personal baseline ribbon |
| **Steps / Activity** | `#FBBF24` (Warm Amber) | `rgba(251, 191, 36, 0.18)` | Steps, calories, distance bars |
| **SpO2** | `#818CF8` (Indigo) | `rgba(129, 140, 248, 0.22)` | Hourly min–max range bars; dips `<95%` highlighted in `#F43F5E` |
| **Alerts & Strap Fit** | `#FBBF24` (Amber) / `#38BDF8` (Sky) | `rgba(251, 191, 36, 0.10)` / `rgba(56, 189, 248, 0.10)` | Verified `afib` (`code 1`) & `osa` diamond pins on HR (1m/5m); `osa` downward triangles on Sleep swimlanes; daily `wear_fit` (`code 3` ≥30%) pill in Alerts list |
| **Sleep — Deep** | `#3B82F6` (Royal Blue) | — | Deep restorative sleep |
| **Sleep — REM** | `#A855F7` (Violet) | — | REM sleep |
| **Sleep — Light** | `#60A5FA` (Soft Blue) | — | Light sleep |
| **Sleep — Awake** | `#F97316` (Orange) | — | Mid-sleep awakenings |
| **Sleep — Nap** | `#2DD4BF` (Teal) | — | Daytime naps |
| **Stress Zones** | Relaxed `#2DD4BF` · Normal `#60A5FA` · Medium `#FBBF24` · High `#F43F5E` | — | Matches watch `0–100` buckets (`<30`, `30–59`, `60–79`, `≥80`) |
| **Trend Polarity** | Positive `#22C55E` · Neutral `#94A3B8` · Negative `#EF4444` | `12%` opacity pill bg | Direction-aware delta badges (e.g., lower RHR = green) |
| **Unworn / Gap** | `#334155` | Diagonal hatch / dashed | Missing watch slots (never drawn as zero) |

### 2.3 Typography & Layout Grid
- **Font Stack:** Bundled `Inter` (fallback `system-ui, -apple-system, sans-serif`) for UI; `JetBrains Mono` (fallback `ui-monospace, monospace`) for timestamps, Z-scores, and MAC/firmware IDs.
- **Type Scale:**
  - Page/Hero KPI value: `28px`, weight `700`, `tabular-nums`, line-height `1.1`
  - KPI unit / delta pill: `12px`, weight `600`
  - Card title: `14px`, weight `600`, tracking `-0.01em`
  - Chart axis & metadata: `11px`, weight `500`, `--text-secondary`
- **Grid:** Centered container `max-width: 1440px`, `20px` outer padding, `12-column` CSS grid with `16px` gap, card radius `14px`, card inner padding `16px–20px`.

---

## 3. Global App Shell & Sticky Top Bar

The navigation shell stays anchored at the top (`56px` height) so switching timeframes or stepping dates never requires scrolling:

```text
+---------------------------------------------------------------------------------------------------+
| [●] watch-viz   Overview   Trends   Device   |  [Today] [7D] [30D] [1Y]  < Nov 29, 2026 >  | 84% ⚙ |
+---------------------------------------------------------------------------------------------------+
  Left: Brand + 3 Routes                        Center: Timeframe Pills + Date Stepper         Right:
                                                (Keys 1–4, [ / ], 't' for Today)               Battery,
                                                                                               Last Sync
                                                                                               & Goals
```

- **Sync & Battery Pill (`● 12m ago · 84%`):** Green dot if synced within 24h, amber if stale, with lightning icon when charging. Clicking opens `/device`.
- **Settings Popover (`⚙`):** Adjust Daily Step Goal (`8,000`), Sleep Target (`7.5h`), Distance Units (`km` / `mi`), Dark/Light theme, and `Include partial (<50% worn) days` toggle.

---

## 4. Page-by-Page Visual Wireframes

### 4.1 Overview — `Today (1D)` (Intraday Command Center)

Optimized for answering *"How am I doing right now, and how did my day/night unfold hour by hour?"*

```text
+---------------+ +---------------+ +---------------+ +---------------+ +---------------+ +---------------+
| ENERGY        | | SLEEP         | | STEPS         | | RESTING HR    | | OVERNIGHT HRV | | STRESS / SpO2 |
| 74 / 100      | | 7h 42m        | | 6,840         | | 58 bpm        | | 54 ms         | | 31 · 97% min  |
| Peak 91 · +42 | | 92% eff       | | 86% of 8,000  | | -2 vs 30D (↓) | | Optimal (+6)  | | Normal · OK   |
| [~~~spark~~~] | | [===bar====]  | | [========---] | | [~~~spark~~~] | | [~~~spark~~~] | | [~~~spark~~~] |
+---------------+ +---------------+ +---------------+ +---------------+ +---------------+ +---------------+

+-------------------------------------------------------------+ +-----------------------------------------+
| SYNCHRONIZED INTRADAY TIMELINE (Hover aligns all 5 charts)  | | SLEEP ARCHITECTURE (23:18 → 07:00)      |
|                                                             | |                                         |
| Heart Rate (5m)              Min 52 · Avg 68 · Max 134 bpm  | | Awake |   |        |                    |
| 140 |             /\                                        | | REM   |       ===     ====              |
|  90 |      /\    /  \    /\___                              | | Light |  === ===  ====    ===           |
|  50 |_____/  \__/....\__/.....\____  (dashed = RHR 58)      | | Deep  | ==      ==                      |
|     +-----------------------------------------------------+ | |       23:18         03:00         07:00 |
|                                                             | |                                         |
| Energy Score (5m)            Wake 91 → Now 74 (-17 drain)   | | [Deep 22%][Light 48%][REM 22%][Awk 8%]  |
| 100 |       /‾‾‾‾\                                          | | Deep  1h 42m  ·  REM   1h 40m           |
|  50 |  ___/       \___                                      | | Light 3h 41m  ·  Awake 0h 39m           |
|     +-----------------------------------------------------+ | | Efficiency: 92% · Naps: None            |
|                                                             | +-----------------------------------------+
| Activity (15m Steps) [Steps|Cal|Dist]   Total: 6,840        |
|  800|             ||  |     ||                              | +-----------------------------------------+
|  400|        |  | || ||  |  || |                            | | TODAY'S CONTEXT & COVERAGE              |
|     +-----------------------------------------------------+ | | Wear Coverage:  94% (271/288 slots)     |
|                                                             | | HR Zones:       Rest 68% · Light 24%    |
| Stress (30m) & HRV (30m)     Avg Stress 31 · Avg HRV 49 ms  | |                 Mod 6%   · Vig 2%       |
| 100 |            |          |    (bars=Stress, line=HRV)    | | Live Checks:    14:20 SpO2 98% (live)   |
|  30 | _ _ _ _ _ _|_ _ _ _ _ |_ _                            | | Alerts:         None today              |
|     +-----------------------------------------------------+ | +-----------------------------------------+
|                                                             |
| SpO2 (Hourly Min–Max)        Range 96–99% · 0 dips <95%     |
| 100 | | | | | | | | | | | | | | | | | | | | | | | | |       |
|  95 |- - - - - - - - - - - - - - - - - - - - - - - - - - -  |
|     00:00    04:00    08:00    12:00    16:00    20:00 24:00|
+-------------------------------------------------------------+
```

**Key Visual Details on `Today (1D)`:**
- Scrubbing anywhere on the left stack moves a single crisp vertical hairline across all 5 charts and updates a compact floating HUD showing the exact `HH:MM` value for HR, Energy, Steps, Stress, HRV, and SpO2 together.
- Manual/live `point_measurements` appear as glowing diamond pins on HR/SpO2/Stress/HRV so you can spot on-demand checks instantly.

---

### 4.2 Overview — `Week (7D)` (Daily Patterns & Schedule Consistency)

Optimized for spotting weekly rhythm, sleep-schedule drift, and drilling into specific days (clicking any day opens `Today (1D)` for that date):

```text
+---------------------------------------------------------------------------------------------------+
| KPI STRIP (7-Day Averages + Delta vs. Prior 7 Days: e.g. "Steps 8,420 (+11% ↑)" · "RHR 59 (-2 ↓)") |
+---------------------------------------------------------------------------------------------------+

+-----------------------------------------------+ +-------------------------------------------------+
| DAILY STEPS vs. GOAL (Click bar → open day)   | | SLEEP DURATION & BEDTIME CONSISTENCY            |
| 12k |        ██                               | | [Stacked Hours]  [Bedtime–Wake Schedule]        |
|  8k |------- ██ -- ██ ---- ██ -- ██ ----------| | Mon  23:10 [======DEEP/LIGHT/REM======] 06:55   |
|  4k |  ██    ██    ██  ██  ██    ██    ██     | | Tue  23:45    [=====DEEP/LIGHT/REM=====] 07:10  |
|     +-----------------------------------------+ | Wed  00:30       [====DEEP/LIGHT/REM====] 07:35 |
|       Mon   Tue   Wed Thu Fri   Sat   Sun       | | ... (floating bars expose social jetlag!)     |
+-----------------------------------------------+ +-------------------------------------------------+

+-----------------------------------------------+ +-------------------------------------------------+
| HEART RATE RANGE & OVERNIGHT HRV              | | STRESS ZONES (100% Stack) & SpO2 DAILY RANGE    |
|  HR candlestick (min/RHR/avg/max) per day     | |  100% stacked bars (Relaxed/Normal/Med/High)    |
|  + Overnight HRV line over 30D baseline band  | |  + SpO2 min–max range bars with 95% line        |
+-----------------------------------------------+ +-------------------------------------------------+
```

---

### 4.3 Overview — `Month (30D)` (Baselines, Rolling Trends & Habits)

Optimized for separating noise from real change via **7-day rolling averages (SMA-7)**, **personal baseline bands ($\mu_{30} \pm 1\sigma$)**, and **heatmaps**:

```text
+---------------------------------------------------------------------------------------------------+
| KPI STRIP (30-Day Averages + Delta vs. Prior 30 Days)                                             |
+---------------------------------------------------------------------------------------------------+

+---------------------------------------------------------------------------------------------------+
| PERSONAL BASELINE & ROLLING TREND     [Resting HR] [HRV] [Sleep] [Steps] [Stress] [Energy Peak]   |
|                                                                                                   |
|  70 |                         ·                                                                   |
|  65 |  ░░░░░░░░░░·░░░░░░░░░·░░░\░░░░░░░░░░░░░░░░░░░░░  <-- Shaded 30D Baseline Band (μ ± 1σ)      |
|  60 |  ---·---·---\---·---/-----\---·---·---·---·----  <-- Bold 7-Day Rolling Average (SMA-7)     |
|  55 |  ░░░░░░░░░░░░\░░░░░/░░░░░░░░░░░░░░░░░░░░░░░░░░░      (Dots = daily values; hollow = partial)|
|     +-------------------------------------------------------------------------------------------+ |
|       Nov 1                Nov 10                Nov 20                Nov 29                     |
+---------------------------------------------------------------------------------------------------+

+-----------------------------------------------+ +-------------------------------------------------+
| 30-DAY CALENDAR HEATMAP  [Steps|Sleep|Energy] | | TIME-OF-DAY RHYTHM HEATMAP (24h × Mon–Sun)      |
|  M  T  W  T  F  S  S                          | |  Metric: [Stress ▾]  (also HR / Steps)          |
| [■][■][■][□][■][■][■]  Darker = higher value  | |  Mon ░░░░▒▒▓▓▓▒▒░░░░                            |
| [■][■][□][■][■][■][■]  Click cell → 1D view   | |  Tue ░░░░▒▒▓▓▒▒░░░░░  Instantly shows *when*    |
| [■][■][■][■][□][■][■]                         | |  ...                  stress or HR peaks        |
| [■][■][■][■][■][■][ ]                         | |      00h   06h   12h   18h   24h                |
+-----------------------------------------------+ +-------------------------------------------------+
```

---

### 4.4 Overview — `Year (1Y)` (Long-Term Trajectory & Seasonality)

Optimized for macro-level progress without visual clutter:
- **Top:** Full **365-Day Contribution Heatmap** (52 columns × 7 rows, GitHub-style) switchable across `Steps`, `Sleep Duration`, `Energy Peak`, and `Wear Coverage`. Hovering shows the date & exact metric; clicking jumps straight to that day.
- **Middle:** **52-Week / 12-Month Trajectory Charts** (toggleable `Weekly` | `Monthly`) with shaded min–max range envelopes and a smooth 4-week trendline for RHR, HRV, Sleep, Steps, and Stress.
- **Bottom:** **Monthly Summary Table** (12 rows: Month, Wear Days, Avg Steps, Avg Sleep, RHR, Overnight HRV, Avg Stress, Lowest SpO2) with subtle inline progress bars and click-to-drill into that month's `30D` view.

---

### 4.5 Dedicated Page: Trends & Insights (`/trends`)

Dedicated to answering *"What actually changed, what needs attention, and what drives my recovery?"*

```text
+---------------------------------------------------------------------------------------------------+
| PERIOD SCORECARD (Last 30D vs. Prior 30D)     Window: [7D] [30D] [90D] [1Y]   [✓ Exclude partial] |
| +------------------+ +------------------+ +------------------+ +------------------+               |
| | Resting HR       | | Overnight HRV    | | Sleep Duration   | | Daily Steps      |               |
| | 58.4 bpm         | | 53.2 ms          | | 7h 28m           | | 8,610            |               |
| | -2.1 bpm (-3.5%) | | +4.8 ms (+9.9%)  | | +18m (+4.2%)     | | +940 (+12.3%)    |               |
| | [↗ Improving]    | | [↗ Improving]    | | [→ Stable]       | | [↗ Improving]    |               |
| +------------------+ +------------------+ +------------------+ +------------------+               |
+---------------------------------------------------------------------------------------------------+

+-----------------------------------------------+ +-------------------------------------------------+
| ANOMALY & RECOVERY WATCHLIST                  | | WEEKDAY vs. WEEKEND SPLIT                       |
| ! Nov 24 · Recovery Strain                    | |              Mon–Fri      Sat–Sun     Delta     |
|   RHR 65 bpm (+1.9σ) & HRV 38 ms (-1.6σ)     | | Sleep        7h 08m       8h 14m     +1h 06m    |
| ! Nov 19 · Overnight SpO2 Dip                 | | Bedtime      23:14        00:22      +68 min    |
|   Min SpO2 93% at 03:00 (below 95% threshold) | | Steps        7,920        9,840      +1,920     |
| ✓ Last 7 days: All metrics within baseline    | | Avg Stress   38           27         -11        |
+-----------------------------------------------+ +-------------------------------------------------+

+---------------------------------------------------------------------------------------------------+
| CROSS-METRIC CORRELATION EXPLORER                                                                 |
| Presets: [Sleep → Next-Day Energy]  [HRV → Stress]  [Steps → Deep Sleep]  [Bedtime → Efficiency]  |
|                                                                                                   |
|  Energy Peak                                              Summary:                                |
|  100 |             ·  ·  /                                Pearson r = +0.64 (Moderate-Strong)     |
|   80 |        ·  ·   / ·                                  Spearman ρ = +0.61                      |
|   60 |     ·   / ·                                        Sample: n = 28 complete days            |
|   40 |   · /                                              Lag: Night t → Day t+1                  |
|      +-----------------------------                       Note: Correlation ≠ causation.          |
|       5h   6h   7h   8h   9h  Sleep                                                               |
+---------------------------------------------------------------------------------------------------+
```

---

### 4.6 Dedicated Page: Daily Notes & Sleep Ground Truth (`/notes`)

Dedicated to reviewing, searching, and logging daily context and actual sleep windows so future multi-sensor (HR + SpO2) sleep inference has clean labeled data:

```text
+---------------------------------------------------------------------------------------------------+
| DAILY NOTES & SLEEP GROUND TRUTH                                   [Logged Days: 12] [Labeled: 9] |
+---------------------------------------------------------------------------------------------------+

+-----------------------------------------------+ +-------------------------------------------------+
| Edit date: [ 2026-11-29 ]   View day charts ↗ | | [🔍 Search notes, tags, or YYYY-MM-DD…        ] |
+-----------------------------------------------+ +-------------------------------------------------+
| DAILY NOTES & SLEEP LOG        Nov 29, 2026   | | Nov 29, 2026 (2026-11-29)   Quality 4/5 Charts↗ |
| Actual Sleep: [ 23:30 ] → [ 07:15 ]   7h 45m  | | [Actual: 23:30 → 07:15 (7h 45m)]                |
| Watch: 23:45 → 07:10 (7h 25m)  +20m vs watch  | | [Watch:  23:45 → 07:10 (7h 25m)]                |
| Sleep quality: [1] [2] [3] [4] [5]            | | Went for a 5k run; watch missed early sleep.    |
| Daytime naps:                       + Add nap | | #workout  #late_caffeine                        |
| Context Tags: [Workout] [Watch off] [+custom] | +-------------------------------------------------+
| Activity & Sleep Notes (all fields optional): | | Nov 28, 2026 (2026-11-28)              Charts↗  |
| [ ... ]                         [ Save Note ] | | [Watch: none]  Rest day, took watch off at 22h. |
+-----------------------------------------------+ +-------------------------------------------------+
```

---

### 4.7 Utility Page: Device & Sync Status (`/device`)
- **Watch Identity Card:** `HK13_XXXX`, MAC `AA:BB:CC:DD:EE:FF`, Firmware `HK13_1.00.10_260902`, Hardware `HK13_V1.0`, plus active sensor intervals (`HR 10m`, `SpO2 Hourly`, `Stress 30m`, `HRV 30m`).
- **Battery History Chart:** Smooth battery % area chart with green vertical markers for charging sessions and estimated battery life per charge.
- **Sync Audit Log Table:** Recent `sync_runs` (timestamp, status pill `completed`/`partial`, lookback days, expandable per-domain `inserted / updated / unchanged` breakdown) + `device_alerts` feed.

---

## 5. Interaction, Polish & Edge-Case Design

1. **Zero-Jitter Updates:** When stepping dates (`←` / `→`) or toggling timeframes, existing charts morph smoothly in place (via TanStack Query `keepPreviousData` + ECharts `setOption`) instead of flashing blank spinners.
2. **Keyboard-First Power Navigation:**
   - `1` = Today, `2` = 7D, `3` = 30D, `4` = 1Y
   - `[` / `]` = Previous / Next window
   - `t` = Jump to Today
   - `⌘S` / `Ctrl+S` = Save daily note when focused inside the Notes editor (global shortcuts automatically pause inside text inputs)
3. **Graceful Day-1 / Sparse Data States:**
   - If only 1–4 days exist in SQLite, `Today (1D)` renders in full glory, while 30-day baseline bands and correlation cards display clean, calm inline callouts (e.g., *"Personal baseline unlocks after 5 complete days — 2/5 collected"*).
4. **Unworn Day Transparency:**
   - Partial days (`< 50%` HR coverage) render as hollow/dashed markers in multi-day charts with a clear tooltip note (`32% wear coverage — excluded from averages`), never silently dragging down averages.
5. **Responsive Layout:**
   - Desktop (`≥1280px`): 6-col KPI strip + 8/4 asymmetric intraday layout.
   - Tablet (`768–1279px`): 3×2 KPI grid + stacked full-width charts.
   - Mobile (`<768px`): 2×3 KPI grid + scrollable timeframe bar.
