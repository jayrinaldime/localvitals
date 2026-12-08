# Visual & UI Design Specification: Android Companion App (`android_app/`)

> **Status:** Approved Design (Ready for Implementation — MVP v1)  
> **Target Platform:** Android 15–17 (`minSdk = 35`, `compileSdk = 37`, `targetSdk = 37`) · Jetpack Compose + Material 3  
> **Related Docs:** [`prd.md`](./prd.md) · [`architectural_design.md`](./architectural_design.md) · [`decisions.md`](../../decisions.md) (`D-020`)

---

## 1. Visual Design System

The Android app is designed as a **native Material 3 sibling** to `web_dashboard/`, sharing the exact same dark-first color language and metric accents so switching between desktop and phone feels seamless.

### 1.1 Color Palette (1:1 Parity with `web_dashboard/frontend/src/index.css`)

Android Material You wallpaper tinting (`dynamicColor`) is intentionally **disabled** so metric colors and surfaces match `web_dashboard/` identically in both Dark and Light modes.

| Token (`index.css`) | Dark Theme | Light Theme | Usage |
| --- | --- | --- | --- |
| `--bg-canvas` | `#090C12` | `#F8FAFC` | Screen background (edge-to-edge behind status & nav bars) |
| `--bg-surface` | `#111622` | `#FFFFFF` | Primary cards (`viz-card`), bottom navigation bar |
| `--bg-elevated` | `#182032` | `#F1F5F9` | Pills (`viz-pill`), chips, modals, bottom sheets |
| `--border-subtle` | `rgba(255,255,255,0.08)` | `rgba(15,23,42,0.10)` | 1dp subtle card hairline (+ light shadow in Light mode) |
| `--border-focus` | `rgba(56,189,248,0.45)` | `rgba(2,132,199,0.45)` | Active inputs, selected profile/cards |
| `--text-primary` | `#F1F5F9` | `#0F172A` | Metric values, headings |
| `--text-secondary` | `#94A3B8` | `#475569` | Card labels, subtitles |
| `--text-muted` | `#64748B` | `#64748B` | Timestamps, secondary hints |
| `--metric-energy` | `#38BDF8` (Sky) | `#0284C7` | Energy Score, primary CTA buttons, active nav tab |
| `--metric-hr` | `#FB7185` (Rose) | `#E11D48` | Resting HR, live HR waveform |
| `--metric-hrv` | `#34D399` (Emerald) | `#059669` | HRV card, "Synced" / "Home Wi-Fi" status dot |
| `--metric-steps` | `#FBBF24` (Amber) | `#B45309` | Steps progress, "Offline / Pending push" indicator |
| `--metric-spo2` | `#818CF8` (Indigo) | `#4F46E5` | SpO2 readout & range (`--metric-spo2-dip`: `#F43F5E`) |
| `--sleep-*` | Deep `#3B82F6` · REM `#A855F7` · Light `#60A5FA` · Awake `#F97316` · Nap `#2DD4BF` | Same (`#2563EB` / `#0F766E` text contrast) | Sleep hypnogram & stage summary bar |
| `--stress-*` | Relaxed `#2DD4BF` · Normal `#60A5FA` · Medium `#FBBF24` · High `#F43F5E` | Relaxed `#0F766E` · Normal `#2563EB` · Medium `#B45309` · High `#E11D48` | Stress zone badges & bars |

### 1.2 Theme Modes (`System` · `Light` · `Dark`)
The app supports **Light** and **Dark** themes with 3 clean user-selectable options in **Settings → Theme** (stored locally in DataStore):

1. **System *(Default)*:** Follows Android's built-in system Dark Theme setting (including Android's native Sunset-to-Sunrise / Bedtime automatic day-to-night schedule).
2. **Light:** Permanently Light mode.
3. **Dark:** Permanently Dark mode.

### 1.3 Layout & Android 15–17 Ergonomics
- **Edge-to-Edge by Default:** Transparent status and gesture navigation bars with Compose `WindowInsets` padding.
- **Typography:** Clean geometric sans-serif (`Inter` / Android system `Roboto Flex`) with strong display hierarchy (`40–48sp` hero metrics, `24–28sp` card values, `12sp` quiet labels) and **tabular numerals** (`fontFeatureSettings = "tnum"`) so values never jitter.
- **Sleek Tonal Surfaces (No Heavy Box Borders):** `16dp` outer screen padding, `12–14dp` vertical spacing, generous `24–28dp` corner radii, soft tonal surface separation (`#090C12` → `#111622` in Dark; `#F8FAFC` → `#FFFFFF` with soft ambient elevation in Light), and an un-boxed **Energy Score** hero featuring a subtle sky-blue radial glow.
- **Floating Pill Bottom Navigation (Daily Tabs):** Translucent frosted pill bar floating above the Android gesture bar (no hard flat top divider) reserved exclusively for daily health-tracking views:
  1. **Today** — Daily overview, Energy Score, sleep, vitals, body snapshot, today's note.
  2. **Workout** — Weekly split schedule, readiness nudge, exercise catalog, plan builder, and active workout checklist.
  3. **Diet** — Offline-first calorie, macro, and hydration tracking, `Snap / Scan` smart-cascade camera/gallery (Barcode → EN/JP OCR → multi-angle Meal Photo Inbox with GPS & Share Sheet), `1-Tap` smart food picker, and in-slot pending meals & logged meal photo gallery.
  4. **Body** — Offline-first Body Weight / Height tracker, BMI, and 30-day trend sparkline.
  5. **Notes** — Offline-first Daily Notes (sleep ground-truth, nap windows, tags, notes).
- **Clean Top App Bar (`WatchTopBar`):** Shows the active tab title on the **left** and a tappable **Profile Avatar** (with an optional subtle low-battery indicator dot) on the **top-right**. Tapping the top-right avatar pushes **Settings** as a full-screen destination with a `← Settings` top bar (hiding `FloatingNavPill`).
- **Unified Settings Hub (`SettingsScreen`):** Consolidates personal identity, watch hardware, and app/server configuration in one scrollable view:
  1. **Profile** — Active profile summary card (avatar, name, units, age/sex; tap to switch/edit/create profiles).
  2. **Watch** — Unified paired-watch card (tappable battery pill → battery history, Find Watch), Watch Sensor Settings, and configurable Low-Battery Alerts (or `Scan & Pair` + `BlePairingSheet` when unpaired).
  3. **Server & Sync** — Server URLs + sync diagnostics (Connection mode, Last Watch Sync, Last Server Sync, Pending count).
  4. **Home Wi-Fi** — Home Wi-Fi SSID management for LAN server sync routing.
  5. **Offline Storage** — Local retention window (`1M`–`3Y`) and local DB size.
  6. **Diet & Scanner** — Per-profile **Open Food Facts Lookup** toggle (enabled by default; opt out to restrict barcode lookups to local Food Library and Label OCR).
  7. **Theme & About** — `System` / `Light` / `Dark` selector, app version, and Open-Source Licenses.
- **Pinned Shared Date Header (`WatchDateHeader`):** **Today**, **Workout**, **Diet**, **Notes**, and **MetricDetailScreen** share a pinned pill-style date stepper with calendar picker and quick **Today** shortcut (`allowFutureDates = true` on Workout, Diet, and Notes).

---

## 2. First-Launch & Navigation Flow

```mermaid
flowchart TD
    A["Launch App (First Time)"] --> B{"Welcome Screen"}
    B -->|"Connect to Home Server"| C["Server Setup\n(LAN URL, optional VPN, Token)"]
    C --> D["Test Connection\nGET /api/v1/users"]
    D -->|"Existing Profiles Found"| E["Select Profile\n(e.g. Alex / Sam)"]
    E --> F["Home Wi-Fi & Retention\n(SSID + 1M..3Y + Optional BLE)"]
    F --> G["Initial Sync\nGET /api/v1/sync/mobile/pull"]
    G -->|"Server has data"| H["Today Dashboard (Populated)"]
    G -->|"Server is empty"| I["Today Dashboard (Empty State)"]

    B -->|"Start Offline (No Server Yet)"| J["Create Local Profile\n(Name, Units, Timezone)"]
    J --> K{"Have HK13_XXXX Watch?"}
    K -->|"Pair Now"| L["BLE Scan & Pair"] --> I
    K -->|"Skip for Now"| I
```

---

## 3. Flow A: Initial Launch & Onboarding

### 3.1 Welcome Screen (First Open)
Clean, zero-clutter welcome screen—no cloud login, no account creation.

```text
┌─────────────────────────────────────┐
│ 9:41                        5G  88% │
├─────────────────────────────────────┤
│                                     │
│             ╭─────────╮             │
│             │  ◉ ───  │             │
│             │  PULSE  │             │
│             ╰─────────╯             │
│                                     │
│      Watch Health Companion         │
│   Private, offline-first health     │
│   tracking for your watch & server. │
│                                     │
│   • Works 100% offline              │
│   • Syncs with your home server     │
│   • Zero cloud accounts             │
│                                     │
│  ┌───────────────────────────────┐  │
│  │   Connect to Home Server      │  │  ◀ Primary CTA (Sky #38BDF8)
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │  Start Offline on This Phone  │  │  ◀ Secondary Outlined CTA
│  └───────────────────────────────┘  │
│                                     │
│    You can connect a server or      │
│    pair a watch anytime in Settings.│
│                                     │
└─────────────────────────────────────┘
```

### 3.2 Connect to Home Server (Existing Server Path)
Validates connectivity before proceeding so misconfigured URLs or tokens are caught immediately.

```text
┌─────────────────────────────────────┐
│ ←  Connect to Home Server     1 / 3 │
├─────────────────────────────────────┤
│                                     │
│  Local Home Server URL              │
│  ┌───────────────────────────────┐  │
│  │ http://192.0.2.10:8765        │  │
│  └───────────────────────────────┘  │
│  Used automatically on Home Wi-Fi.  │
│                                     │
│  Remote / VPN URL (Optional)        │
│  ┌───────────────────────────────┐  │
│  │ https://watch.vpn.example     │  │
│  └───────────────────────────────┘  │
│  Fallback when away from home.      │
│                                     │
│  API Token (Optional)               │
│  ┌───────────────────────────────┐  │
│  │ ••••••••••••••••         [👁] │  │
│  └───────────────────────────────┘  │
│  Stored encrypted in Android        │
│  Keystore.                          │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ ✓ Connected (LAN · v2 schema) │  │  ◀ Live test result card
│  │   Found 2 profiles on server  │  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │           Continue            │  │
│  └───────────────────────────────┘  │
└─────────────────────────────────────┘
```

### 3.3 Choose Profile & Configure Home Wi-Fi / Retention
If the server already has profiles and watch history, the user picks their profile and sets Home Wi-Fi + offline retention.

```text
┌─────────────────────────────────────┐
│ ←  Select Your Profile        2 / 3 │
├─────────────────────────────────────┤
│                                     │
│  Who is using this phone?           │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ ● [AL]  Alex          Metric  │  │  ◀ Selected (Sky border)
│  │         Watch: HK13_XXXX      │  │
│  │         Last data: Today 09:30│  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ ○ [SA]  Sam         Imperial  │  │
│  │         No watch assigned     │  │
│  │         Last data: Yesterday  │  │
│  └───────────────────────────────┘  │
│                                     │
│  ─────────────────────────────────  │
│  Home Wi-Fi (BLE Handoff)     3 / 3 │
│  ┌───────────────────────────────┐  │
│  │ Current Wi-Fi: MyHomeWiFi     │  │
│  │ [ Use as Home Wi-Fi ✓ ]       │  │
│  └───────────────────────────────┘  │
│  Phone pauses watch BLE at home so  │
│  your server syncs without conflict.│
│                                     │
│  Offline History Stored on Phone    │
│  [1M*]  [3M]  [6M]  [1Y]  [2Y] [3Y] │
│                                     │
│  ┌───────────────────────────────┐  │
│  │     Sync & Open Dashboard     │  │
│  └───────────────────────────────┘  │
└─────────────────────────────────────┘
```

### 3.4 Initial Sync Overlay (When Server Already Has Data)
Shown briefly (~1–3 seconds for 30 days) while `GET /api/v1/sync/mobile/pull` hydrates the local Room database:

```text
┌─────────────────────────────────────┐
│                                     │
│              ╭───────╮              │
│              │  ↻    │              │
│              ╰───────╯              │
│                                     │
│       Syncing Alex's History        │
│       Pulling last 30 days...       │
│                                     │
│   ✓ Daily summaries & Energy (30d)  │
│   ✓ Daily notes & body logs (18)    │
│   ↻ Intraday vitals & sleep...      │
│                                     │
│   ██████████████░░░░░░░░   68%      │
│                                     │
└─────────────────────────────────────┘
```

---

## 4. Flow B: Empty State (No Watch Yet / No Data Yet)

A core principle of this platform is **zero fabricated metrics**—when there is no watch or no data yet, the UI never displays fake `0 bpm` or `0%` SpO2 scores. Instead, it shows a calm, immediately useful workspace centered around what the user *can* log right now.

### 4.1 `Today` Tab — No Watch & No Data Yet

```text
┌─────────────────────────────────────┐
│ 9:41                        5G  88% │
│ Today          [ ○ Local Only    ]  │
├─────────────────────────────────────┤
│         ‹  Today, Dec 5  ›          │
│                                     │
│  ┌───────────────────────────────┐  │
│  │  Ready when you are, Alex     │  │
│  │                               │  │
│  │  No watch telemetry or logs   │  │
│  │  recorded for today yet.      │  │
│  │                               │  │
│  │  [ + Log Weight ] [ + Note ]  │  │
│  └───────────────────────────────┘  │
│                                     │
│  GETTING STARTED                    │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ ⌚ Pair a Watch (Optional)  › │  │
│  │    Connect HK13_XXXX via BLE  │  │
│  │    for HR, Sleep, SpO2 & HRV  │  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ ☁ Connect Home Server      › │  │  ◀ Hidden if already connected
│  │    Sync with web_dashboard    │  │
│  │    and enable Energy Score    │  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ ⚖ Track Body & Sleep Notes › │  │
│  │    Works 100% offline anytime │  │
│  └───────────────────────────────┘  │
│                                     │
├─────────────────────────────────────┤
│  [Today]   Logs    Watch   Settings │
└─────────────────────────────────────┘
```

### 4.2 `Watch` Tab — No Watch Paired Yet

```text
┌─────────────────────────────────────┐
│ Watch          [ ○ No Watch      ]  │
├─────────────────────────────────────┤
│                                     │
│              ╭───────╮              │
│              │  ⌚   │              │
│              ╰───────╯              │
│                                     │
│         No Watch Connected          │
│                                     │
│  Pair an HK13_XXXX smartwatch to    │
│  sync Heart Rate, Sleep, Steps,     │
│  SpO2, Stress, and HRV on the go.   │
│                                     │
│  ┌───────────────────────────────┐  │
│  │      Scan for HK13 Watch      │  │  ◀ Prompts BLUETOOTH_SCAN /
│  └───────────────────────────────┘  │    BLUETOOTH_CONNECT (API 35+)
│                                     │
│  ┌───────────────────────────────┐  │
│  │ ℹ Don't have a watch yet?     │  │
│  │   You can still log daily     │  │
│  │   sleep notes, body weight,   │  │
│  │   and height in the Logs tab. │  │
│  └───────────────────────────────┘  │
│                                     │
├─────────────────────────────────────┤
│   Today    Logs   [Watch]  Settings │
└─────────────────────────────────────┘
```

---

## 5. Flow C: Populated App & Daily Usage (Existing Server Data)

Once connected to a server with existing history (or after syncing a watch / adding logs), the app opens directly to the populated **Today** dashboard.

### 5.1 `Today` Tab — Populated (At Home, Synced)

```text
┌─────────────────────────────────────┐
│ 9:41                      WiFi  88% │
│ Today       [ ● Home · Synced 2m ]  │
├─────────────────────────────────────┤
│         ‹  Today, Dec 5  ›          │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ ENERGY SCORE           Peak 86│  │
│  │   ╭─────╮                     │  │
│  │   │  78 │  Good Recovery      │  │  ◀ Sky (#38BDF8) radial arc
│  │   ╰─────╯  ▂▃▅▇▇▆▅▅▆▆▅▄      │  │    + intraday 5m sparkline
│  │            00:00       09:30  │  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ SLEEP             7h 42m  ★4  │  │  ◀ ★4 badge if ground-truth
│  │ 23:18 ──────────────── 07:00  │  │    note logged
│  │ ████▓▓▓░░░░███▓▓▓░░░          │  │  ◀ Deep/REM/Light/Awake bar
│  │ Deep 1h52m · REM 1h48m        │  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌──────────────┐ ┌──────────────┐  │
│  │ ♥ RESTING HR │ │ 👣 STEPS     │  │
│  │   56 bpm     │ │   6,420      │  │
│  │   Range 52-94│ │   64% of 10k │  │
│  └──────────────┘ └──────────────┘  │
│  ┌──────────────┐ ┌──────────────┐  │
│  │ ◉ SPO2       │ │ ∿ HRV / STR  │  │
│  │   98% avg    │ │   62 ms HRV  │  │
│  │   Min 95%    │ │   28 Relaxed │  │
│  └──────────────┘ └──────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ ⚖ BODY        72.4 kg · BMI 22│  │
│  │   -0.6 kg (30d)  [ + Log ]    │  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ 📝 TODAY'S NOTE        [Edit] │  │
│  │   #workout #good-sleep        │  │
│  │   "Morning gym session felt…" │  │
│  └───────────────────────────────┘  │
├─────────────────────────────────────┤
│  [Today]   Logs    Watch   Settings │
└─────────────────────────────────────┘
```

### 5.2 `Today` Tab — Away & Offline State (Queued Local Edits)
When away from home without internet/VPN, everything remains browsable from Room and edits show a clear amber pending badge:

```text
┌─────────────────────────────────────┐
│ 14:22                       No Svc  │
│ Today     [ ● Offline · 2 pending ] │  ◀ Tapping opens Sync Status sheet
├─────────────────────────────────────┤
│ ┌─────────────────────────────────┐ │
│ │ ✈ Offline · Phone BLE Active    │ │  ◀ Compact amber/slate strip
│ │   2 local changes queued        │ │
│ └─────────────────────────────────┘ │
│         ‹  Today, Dec 5  ›          │
│  ... (Full Room-backed KPIs) ...    │
```

---

### 5.3 `Logs` Tab — Daily Notes & Body Tracking (100% Offline)

Uses a top Material 3 segmented switch (`Daily Notes` | `Body`). Every save writes immediately to Room (`syncState = PENDING_PUSH`) and triggers a non-blocking foreground sync when online.

#### A. `Logs → Daily Notes`

```text
┌─────────────────────────────────────┐
│ Logs        [ ● Home · Synced 2m ]  │
├─────────────────────────────────────┤
│   [  Daily Notes  ]  [   Body   ]   │  ◀ Segmented Toggle
│                                     │
│         ‹  Today, Dec 5  ›          │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ SLEEP GROUND-TRUTH            │  │
│  │                               │  │
│  │  Bedtime        Wake Time     │  │
│  │ [ 23:15 ]      [ 07:00 ]      │  │
│  │                               │  │
│  │  Sleep Quality                │  │
│  │  [1]  [2]  [3]  [4*]  [5]     │  │
│  │                               │  │
│  │  Had a Nap?            [ ○  ] │  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ TAGS & NOTES                  │  │
│  │                               │  │
│  │ [workout*] [caffeine] [travel]│  │
│  │ [alcohol]  [sick]  [+ custom] │  │
│  │                               │  │
│  │ ┌───────────────────────────┐ │  │
│  │ │ Felt rested after 7.5h.   │ │  │
│  │ │ Upper body workout at 8am.│ │  │
│  │ └───────────────────────────┘ │  │
│  │                               │  │
│  │  ● Saved locally · Synced ✓   │  │
│  │  ┌─────────────────────────┐  │  │
│  │  │       Save Note         │  │  │
│  │  └─────────────────────────┘  │  │
│  └───────────────────────────────┘  │
├─────────────────────────────────────┤
│   Today   [Logs]   Watch   Settings │
└─────────────────────────────────────┘
```

#### B. `Logs → Body`

```text
┌─────────────────────────────────────┐
│ Logs      [ ● Offline · 1 pending ] │
├─────────────────────────────────────┤
│   [  Daily Notes  ]  [   Body*  ]   │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ WEIGHT          72.4 kg       │  │  ◀ Unit-aware (kg / lb)
│  │ BMI 22.3 (Normal) · -0.6kg 30d│  │
│  │                               │  │
│  │  73.2 ───╲                    │  │  ◀ 30-day trend sparkline
│  │           ╲──╲___             │  │
│  │  72.0            ───● 72.4    │  │
│  │                               │  │
│  │  [ + Log Weight ] [ + Height ]│  │
│  └───────────────────────────────┘  │
│                                     │
│  RECENT ENTRIES   [ Weight* | Height ]│
│  ┌───────────────────────────────┐  │
│  │ Dec 5   72.4 kg · 16.2% BF  ● │  │  ◀ Amber dot = Pending Push
│  │         "Morning fasted"      │  │
│  ├───────────────────────────────┤  │
│  │ Dec 2   72.7 kg             ✓ │  │  ◀ Emerald check = Synced
│  ├───────────────────────────────┤  │
│  │ Nov 28  73.0 kg             ✓ │  │
│  └───────────────────────────────┘  │
│  Tap any entry to edit or delete.   │
├─────────────────────────────────────┤
│   Today   [Logs]   Watch   Settings │
└─────────────────────────────────────┘
```

---

### 5.4 `Watch` Tab — Unified Paired Controls & Battery Alerts

> Watch controls (`Find Watch`, `Sensor Settings`, `Battery Alerts`, and tapping the battery pill for `MetricType.BATTERY` history) are **always available** regardless of Home Wi-Fi / VPN / Offline state (`AD-014`). Live on-demand measurements (`0x69`/`0x6A`) are launched via **"Measure Live"** directly inside Heart Rate, SpO2, and HRV/Stress **Metric Detail** views.

```text
┌─────────────────────────────────────┐
│ Watch                               │
├─────────────────────────────────────┤
│  ┌───────────────────────────────┐  │
│  │ ⌚ HK13_XXXX    [🔋 84%  ›]   │  │  ◀ Tappable battery pill → Battery History
│  │    Last synced 4m ago         │  │
│  │  [ 🔔 Find Watch ]            │  │  ◀ Sends 0x50 / 0x72 vibrate
│  └───────────────────────────────┘  │
│                                     │
│  SENSOR SETTINGS                    │
│  ┌───────────────────────────────┐  │
│  │ Heart Rate Interval     5 min │  │  ◀ Edits desired_device_configs
│  │ Auto SpO2 Monitoring     [● ] │  │    (applied via BLE or server)
│  │ Auto Stress Monitoring   [● ] │  │
│  │ Auto HRV Monitoring      [● ] │  │
│  └───────────────────────────────┘  │
│                                     │
│  BATTERY ALERTS                     │
│  ┌───────────────────────────────┐  │
│  │ Low-Battery Alert        [● ] │  │  ◀ 1x per discharge cycle
│  │ Alert Threshold          15%  │  │    (5%–50% slider, auto-dismiss
│  │ ──●─────────────────────────  │  │     on charge / +5% hysteresis)
│  └───────────────────────────────┘  │
├─────────────────────────────────────┤
│   Today    Logs   [Watch]  Settings │
└─────────────────────────────────────┘
```

---

### 5.5 `Settings` Tab — Server, Profiles, Wi-Fi & Retention

```text
┌─────────────────────────────────────┐
│ Settings                            │
├─────────────────────────────────────┤
│  PROFILE                            │
│  ┌───────────────────────────────┐  │
│  │ (🖼) Alex · Metric · Tokyo  › │  │  ◀ Shows 256×256 WebP avatar (or
│  │      Tap to switch or edit    │  │    initials fallback); tap to open
│  │      photo & profile details  │  │    ProfileEditorSheet (Avatar, Name,
│  └───────────────────────────────┘  │    Units, Timezone, Birth Year + ~Age,
│                                     │    Sex, Switch/Refresh/Add Profile)
│                                     │
│  SERVER                             │
│  ┌───────────────────────────────┐  │
│  │ Local LAN   http://192.0.2.10 │  │  ◀ ● Reachable
│  │ Remote VPN  watch.vpn.example │  │  ◀ ○ Standby
│  │ API Token   Configured ✓      │  │
│  │ Connection  Local LAN         │  │
│  │ Last Watch  4m ago            │  │
│  │ Last Server 2m ago            │  │
│  │ Pending     0 local changes   │  │
│  │ [      Server Settings      ] │  │
│  └───────────────────────────────┘  │
│                                     │
│  LOCAL WI-FI                        │
│  ┌───────────────────────────────┐  │
│  │ Local SSIDs MyHomeWiFi      › │  │
│  │ Server Sync Local LAN         │  │
│  └───────────────────────────────┘  │

> Tapping **Local SSIDs** opens `ManageHomeWifiSheet` (**Manage Local Wi-Fi**), which automatically detects the current Wi-Fi SSID on display (requesting `ACCESS_FINE_LOCATION` if needed) and pre-fills **Add Wi-Fi SSID** when not yet added (`AD-015`).
│                                     │
│  OFFLINE STORAGE                    │
│  ┌───────────────────────────────┐  │
│  │ Keep Local History            │  │
│  │ [1M*] [3M] [6M] [1Y] [2Y][3Y] │  │
│  │ Local DB: 4.2 MB (30 days)    │  │
│  └───────────────────────────────┘  │
│                                     │
│  THEME & ABOUT                      │
│  ┌───────────────────────────────┐  │
│  │ Theme                         │  │
│  │  [ System* ] [ Light ] [ Dark]│  │  ◀ 3-way selector
│  │ Version     v1.0.0 (12)       │  │  ◀ BuildConfig.VERSION_NAME/CODE
│  │ Open-Source Licenses        › │  │  ◀ Auto-generated via AboutLibraries
│  └───────────────────────────────┘  │
├─────────────────────────────────────┤
│   Today    Logs    Watch  [Settings]│
└─────────────────────────────────────┘
```

---

## 6. Charting & Metric Detail Strategy (Native Compose)

While `web_dashboard/` renders a 6-chart desktop stack with **Apache ECharts**, the Android app renders charts natively using **Jetpack Compose Canvas / Vico** (no WebView overhead, 60/120fps scrolling, instant offline rendering, and seamless System/Light/Dark theme transitions).

### 6.1 Two-Level Mobile Pattern (Glance → Tap to Inspect)
- **Level 1 (`Today` Dashboard):** Each KPI card shows a compact, one-thumb scannable visualization using the exact same metric colors as `web_dashboard`.
- **Level 2 (Metric Detail Screen):** Tapping any KPI card opens a full-width detail view with `1D` / `7D` / `30D` range chips and **finger-drag scrubbing** that updates a fixed top readout pill (so the user's finger never covers a floating hover tooltip).

| Metric | Web (`ECharts`) | Mobile Card (`Today`) | Mobile Detail Screen (Tap Card) |
| --- | --- | --- | --- |
| **Energy Score** | 5m area/line (`288` slots) | Radial arc + 24h mini sparkline | Full 24h area curve (`1D`) / daily peak & avg bars (`7D`/`30D`) |
| **Sleep** | Custom stage hypnogram | Proportional Deep/REM/Light/Awake bar | Full hypnogram blocks (`1D`) / stacked daily stage bars (`7D`/`30D`) |
| **Heart Rate** | 5m line + resting HR dashed line | Resting HR + min/max range | Full 24h HR line + dashed resting HR baseline (`1D`) / min-avg-max range (`7D`/`30D`) |
| **Steps** | 15m activity bars | Daily total + goal progress bar | 15m/hourly bar chart (`1D`) / daily bars with goal dashed line (`7D`/`30D`) |
| **Stress & HRV** | Dual-axis bars + line | Combined compact summary | Two stacked clean panels (avoids cramped dual-axis on ~390dp width) |
| **SpO2** | Hourly range bars + dip line | Avg & min readout | Hourly min–max range bars + dip threshold dashed line |
| **Body Weight** | Line + BMI trend | Latest weight + 30d delta + sparkline | Full weight & BMI trend line with entry markers (`30D`/`90D`/`1Y`) |

### 6.2 Example Metric Detail Screen (Heart Rate — Touch Scrub)

```text
┌─────────────────────────────────────┐
│ ←  Heart Rate          Today, Dec 5 │
├─────────────────────────────────────┤
│        [ 1D* ]  [ 7D ]  [ 30D ]     │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ 08:15 AM        118 bpm       │  │  ◀ Fixed scrub readout (updates
│  │ Resting 56 · Min 52 · Max 134 │  │    smoothly as finger drags)
│  │                               │  │
│  │ 140 ┤         ╱╲              │  │
│  │ 100 ┤        ╱  ╲             │  │  ◀ Rose (#FB7185 / #E11D48)
│  │  60 ┤──┄┄┄┄┄╱┄┄┄┄╲┄┄┄┄┄┄┄┄┄┄  │  │  ◀ Dashed Resting HR baseline
│  │     └───────┼───────────────  │  │
│  │     00:00  08:15       23:55  │  │
│  └───────────────────────────────┘  │
│                                     │
│  SUMMARY                            │
│  ┌──────────────┐ ┌──────────────┐  │
│  │ Resting HR   │ │ Average HR   │  │
│  │   56 bpm     │ │   71 bpm     │  │
│  └──────────────┘ └──────────────┘  │
└─────────────────────────────────────┘
```

---

## 7. Interaction & Edge-Case Rules

1. **Instant Optimistic UI:** Every note, weight, height, or sensor setting change writes to Room first and updates the UI immediately—never blocking on network requests.
2. **Unified Pull-to-Refresh (`Today`, `Diet`, `Body`, `Notes`):** Swiping down on `Today`, `Diet`, `Body`, or `Notes` always attempts direct Watch BLE sync (`forceOverride = true`) first when a watch is paired, followed by Server sync (`SyncCoordinator.syncNow()`) whenever the server is reachable (Home LAN or VPN), regardless of Home vs. Away state (`AD-014`). Sync timestamps and pending counts are surfaced in **Settings → Server & Sync**.
3. **Conflict Transparency:** Because `daily_notes` uses non-destructive field-level merge and other tables use LWW by `updated_utc`, conflicts resolve silently without modal interruptions; if a server pull updates the currently viewed date, Room `Flow` smoothly refreshes the screen.
4. **Live Measurement Safety (`0x6A`):** Navigating back, dismissing the Live Measurement bottom sheet, or backgrounding the app automatically sends `0x6A` stop to `HK13_XXXX` so the watch LED does not stay stuck on.
5. **Profile Picture (Offline-First Avatar):** Displayed on the Profile Picker, `Settings → Profile` card, and top bar (falling back to initials when unset). Stored as a private 256×256 EXIF-stripped WebP file in `context.filesDir/avatars/user_<id>.webp` (never as a SQLite BLOB), updated via Android's built-in **Photo Picker** (zero storage permissions needed on Android 15–17), and synced bidirectionally with `/api/v1/users/{id}/avatar` using `avatar_updated_utc`.
6. **App Version & Open-Source Licenses:** `Settings → Theme & About` displays `BuildConfig.VERSION_NAME` + `VERSION_CODE` (also exposed in Android OS App Info) and includes an **Open-Source Licenses** screen auto-generated at build time via `AboutLibraries` (100% offline, tap any library to view its full license text).
7. **Navigation Structure (`AD-024`, `AD-025`):** `FloatingNavPill` holds the 5 daily-use tabs (`Today`, `Workout`, `Diet`, `Body`, `Notes`), while **Profile**, **Watch** hardware/settings, and **Server/App Settings** live behind the top-right **Profile Avatar** in `WatchTopBar`. Future modules (**Blood Pressure**, **Body Circumferences**, **Blood Glucose/CGM**) can plug into `Body` or quick-log sheets without crowding navigation.
