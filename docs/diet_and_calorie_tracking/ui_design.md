# UI & UX Design Specification: Diet & Calorie Counting Tracking

> **Status:** Planned (UI Design Approved)  
> **Target Components:** `android_app/` (Kotlin / Jetpack Compose / Material 3) · `web_dashboard/` (React / Vite / ECharts)  
> **Related Docs:** [`roadmap/diet_and_calorie_tracking.md`](../../roadmap/diet_and_calorie_tracking.md) · [`android_app/docs/ui_design.md`](../../android_app/docs/ui_design.md) · [`web_dashboard/design.md`](../../web_dashboard/design.md) · [`decisions.md`](../../decisions.md) (`D-018`, `D-019`, `D-020`)

---

## 1. Visual Design System & Color Semantics

Both `android_app/` and `web_dashboard/` share the **"Calm Clinical Precision"** dark-first palette (1:1 parity in Dark & Light modes, tabular numerals `tnum` on all numeric readouts):

| Role / Metric | Dark Theme | Light Theme | Usage |
| --- | --- | --- | --- |
| **Canvas / Surface / Elevated** | `#090C12` · `#111622` · `#182032` | `#F8FAFC` · `#FFFFFF` · `#F1F5F9` | Page canvas, cards (`24dp` radius on Android, `14px` on Web), pills/sheets |
| **Calories / Carbs / Primary CTA** | `#38BDF8` (Sky) | `#0284C7` | Primary calorie arc, carb progress bar, `+ Add` / `Save` CTAs, meal markers |
| **Protein / On-Target / Synced** | `#34D399` (Emerald) | `#059669` | Protein bar, on-target status, synced badge, Adaptive TDEE confirmation |
| **Fat / Watch Burn / Caution** | `#FBBF24` (Amber) | `#B45309` | Fat progress bar, watch burn badge, `lean_bulk` under-eating warning, `★ Favorites` |
| **Over-Budget / Alcohol / HR** | `#FB7185` (Rose) | `#E11D48` | `fat_loss` over-budget flag, alcohol auto-tag indicator, HR overlay |
| **Hydration / Water** | `#818CF8` (Indigo) | `#4F46E5` | Daily water progress bar and `+250ml` quick-add chip |
| **OCR / Glucose Overlay** | `#A855F7` (Violet) | `#7C3AED` | Label OCR badge/frame, post-meal CGM/BGM glucose trace on 24h timeline |

### 1.1 Goal-Aware Alert Polarity (`nutrition_goals`)

UI colors, ring states, and chart bar highlights adapt automatically to the user's configured `goal_type`:

| `goal_type` | `target_rate_kg_per_week` | On-Target State | Flagged State |
| --- | --- | --- | --- |
| `fat_loss` | Negative (e.g. `-0.45 kg/wk`) | At or under budget (`Sky` / `Emerald`) | Over budget by `> 100 kcal` (`Rose`) |
| `lean_bulk` | Positive (e.g. `+0.25 kg/wk`) | Near/at lean surplus (`Emerald`) | Under-eating by `> 300–400 kcal` or excessive surplus (`Amber`) |
| `recomp` | `0.0 kg/wk` | Within `±250 kcal` of target (`Sky` / `Emerald`) | Outside tolerance band (`Amber`) |
| `maintenance` | `0.0 kg/wk` | Within `±250 kcal` of TDEE (`Sky` / `Emerald`) | Outside tolerance band (`Amber`) |
| `performance` | `0.0` to `+0.10 kg/wk` | Fueled near/at target (`Emerald`) | Under-fueled (`Amber`) |

---

## 2. Android Companion App UI (`android_app/`)

### 2.1 Navigation Placement (`Logs` Tab)

Diet lives inside the existing **`Logs`** bottom-navigation destination alongside **Daily Notes** and **Body**, preserving the floating pill bottom bar (`Today · Logs · Watch · Settings`) and leaving all existing **Daily Notes** (sleep start/end overrides, sleep quality, naps, tags, custom notes) and **Body** (weight/height/BMI) functionality completely intact.

- **Top Segmented Control (inside `Logs`):** **`[ Diet | Notes | Body ]`**
- **Shared Pinned Date Header (`WatchDateHeader`):** `< Dec 7 >` stays pinned above all three segments so stepping backward/forward by date shows that day's Diet, Daily Notes, and Body entries together.
- **Cross-Segment Sync:**
  - Logging an alcoholic item in **Diet** optionally auto-adds `#alcohol` to that date's **Notes** (`daily_notes`).
  - Weight entries in **Body** feed directly into **Diet**'s Weekly Adaptive TDEE and 7-day rolling weight trend.

### 2.2 Mobile Screen Flow

```mermaid
flowchart LR
    L["Logs Tab\n[ Diet | Notes | Body ]"] -->|"Diet (Default)"| D["1. Diet Today\nBudget Ring, Macros,\nDaily Goal Summary, Meals"]
    L -->|"Notes"| N["Existing Daily Notes\n(Sleep Overrides, Tags, Notes)"]
    L -->|"Body"| B["Existing Body Log\n(Weight, Height, BMI)"]
    D -->|"+ Add / 1-Tap / AI Text"| P["2. Smart Food Picker\nSmart | Combos | AI Text | Manual"]
    D -->|"Barcode / Photo / OCR JP"| S["3. CameraX Scanner\nBarcode | Photo/VLM | Label OCR"]
    D -->|"Copy Yesterday"| D
    P -->|"Confirm & Log"| D
    S -->|"Editable Confirm Card\n(Auto-caches food_items)"| D
```

### 2.3 Screen 1 — `Logs → Diet` (Daily Overview & Meal Timeline)

```text
┌─────────────────────────────────────┐
│ Logs  [Synced]      ‹ Dec 7 ›  [AL] │  ◀ Shared WatchDateHeader + Profile
├─────────────────────────────────────┤
│  [  Diet  ]  [  Notes  ]  [  Body ] │  ◀ Material 3 Segmented Toggle
├─────────────────────────────────────┤
│  ┌───────────────────────────────┐  │
│  │   ╭─────╮   [Fat Loss]        │  │  ◀ Goal-aware radial ring
│  │   │ 725 │   1,275 / 2,000 kcal│  │    (tnum remaining / over)
│  │   ╰─────╯   725 kcal left     │  │
│  │   to go     [Fixed 0%] [380]  │  │  ◀ 0% / 50% eat-back toggle + Burn
│  │                               │  │
│  │  Protein   Carbs     Fat      │  │
│  │  119/155g  137/190g  26/65g   │  │
│  │  [======-] [======-] [===---] │  │
│  │  Fiber 24g · Sugar 19g · Na   │  │  ◀ Optional extended nutrients + BF Goal
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ Daily Goal Summary · Fat Loss │  │  ◀ Unified cross-feature Today card
│  │ 7D Wt: -0.4 kg/wk · TDEE 2480 │  │    (Goal-aware trend + Steps/Workout)
│  │ 7,420 steps · Gym: Push ✓     │  │
│  └───────────────────────────────┘  │
│                                     │
│  [+ 1-Tap] [Barcode] [OCR] [AI Txt] │  ◀ 4 Quick-Log Action Chips
│                                     │
│  ┌───────────────────────────────┐  │
│  │ Water  1.75 / 2.5 L  [+250ml] │  │  ◀ 1-tap hydration increment
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ Breakfast 07:45  405 kcal [+] │  │  ◀ Source badges: 1-Tap, Combo,
│  │ • Greek Yogurt & Whey    340  │  │    Barcode, OCR JP, Photo, AI Text
│  │ • Black Coffee + Oat      65  │  │
│  └───────────────────────────────┘  │
│  ┌───────────────────────────────┐  │
│  │ Dinner     —       0 kcal [+] │  │
│  │ Nothing logged [Copy Yesterday]│ │  ◀ 1-tap repeat yesterday's meal
│  └───────────────────────────────┘  │
├─────────────────────────────────────┤
│   Today   [Logs]   Watch   Settings │  ◀ Frosted floating bottom nav pill
└─────────────────────────────────────┘
```

- **Supported Meal Slots:** `Breakfast`, `Lunch`, `Dinner`, `Snack`, `Pre-Workout`, `Post-Workout` (core slots always visible; `Pre-Workout` and `Snack` appear automatically once logged or selected in the picker).
- **Fixed Budget Default:** Defaults to `0%` workout eat-back (tappable pill to preview/toggle `50%` eat-back) so noisy watch/treadmill calorie estimates do not unintentionally erase a deficit or skew a bulk.
- **Alcohol Tag Indicator:** When an alcoholic beverage is logged, a compact rose chip (`Auto-tagged 'alcohol' in Daily Notes`) confirms linkage to `daily_notes`.

### 2.4 Screen 2 — Smart Food Picker (`Add Food`)

Designed for sub-5-second repeat logging:

- **Top Controls:** Meal slot selector (`Breakfast` / `Lunch` / `Dinner` / `Snack` / `Pre-Workout` / `Post-Workout`) + offline instant search bar across personal `food_items`, saved combos, and previously scanned barcodes.
- **4 Mode Tabs (`Smart` | `Combos` | `AI Text` | `Manual`):**
  1. **`Smart` (Default):** Ranks personal `food_items` by recency, overall frequency, and ~7-day / time-of-day meal-window patterns (e.g., `7d ago · Lunch`, `Frequent (14×)`). Includes a **`★ Favorites`** filter chip and live portion multiplier pills (`0.5×`, `1×`, `1.5×`, `2×`, plus custom grams/ml) that recalculate kcal/macros before 1-tap `+ Add`.
  2. **`Combos`:** Reusable multi-item meal templates (e.g., *"Morning Protein Oatmeal"*, *"Post-Gym Shake + Banana"*) logged with a single tap.
  3. **`AI Text`:** Plain-text meal input (e.g., *"grilled salmon, 200g rice, miso soup"*) sent to the configured local/opt-in AI provider, returning an editable itemized breakdown card before saving.
  4. **`Manual`:** Direct entry for name, serving size, calories, optional macros (protein, carbs, fat, fiber, sugar, sodium), and a **"Save to personal `food_items` for 1-tap reuse"** toggle (enabled by default).

### 2.5 Screen 3 — Zero-Friction CameraX Scanner (`Scan Item`)

Single unified camera screen with a 3-mode pill switcher at the top and a live **editable confirmation card** at the bottom:

1. **`Barcode` (UPC / EAN / JAN-13):** On-device ML Kit barcode scan with tiered resolution indicator:
   - Tier 1: Local `food_items` catalog (instant offline hit).
   - Tier 2: Open Food Facts lookup (self-hosted local index or opt-in REST API) → automatically cached into `food_items`.
2. **`Photo / VLM` (Front-of-Bottle & Plated Meals):** On-device ML Kit text extraction (e.g., brand + `500ml`) matched locally first, falling back to self-hosted home-server Ollama/llama.cpp VLM or opt-in cloud Vision API with confidence badge and editable portions.
3. **`Label OCR` (English & Japanese `栄養成分表示`):** On-device OCR viewfinder parsing back-of-pack nutrition tables (`エネルギー` / `たんぱく質` / `脂質` / `炭水化物` or English equivalents) directly into editable `food_items` fields.

---

## 3. Web Dashboard UI (`web_dashboard/`)

Added as a dedicated **`Diet`** (`/diet`) route in the existing sticky top bar (`Overview · Trends · Diet · Body · Notes · Device`) with **`Today` | `7D` | `30D` | `90D`** timeframe pills and the standard `< Date >` stepper.

### 3.1 Desktop Wireframe (`/diet`)

```text
+---------------------------------------------------------------------------------------------------+
| [●] watch-viz   Overview  Trends  [Diet]  Body  Notes  Device  | [Today][7D][30D][90D] < Dec 7 > |
+---------------------------------------------------------------------------------------------------+

+-----------------------+ +-----------------------+ +-----------------------+ +---------------------+
| TODAY INTAKE vs TARGET| | PROTEIN & MICROS      | | WEEKLY ADAPTIVE TDEE  | | DAILY GOAL SUMMARY  |
| [Fat Loss]            | | 119 g / 155 g         | | 2,480 kcal/day        | | -0.4 kg/wk          |
| 1,275 / 2,000 kcal    | | C 137g · F 26g        | | Goal -0.45 kg/wk      | | Avg Intake 2,035    |
| 725 left · Fixed (0%) | | Fiber 24g · Water 1.8L| | Target BF 14%         | | vs. Burn 2,480      |
+-----------------------+ +-----------------------+ +-----------------------+ +---------------------+

+-----------------------------------------------+ +-------------------------------------------------+
| CALORIE INTAKE vs. TARGET & WATCH BURN (7D)   | | 24h SYNCHRONIZED TIMELINE — MEAL MARKERS        |
|                                               | |   [07:45·405]    [12:30·645]    [17:15·225]     |
| 2500 |   ░█     ░█      ░█      ░█            | |     |               |               |           |
| 2000 |-- ░█ --- ░█ ---- ░█ ---- ░█ -- (Fixed) | |   ~~/\~~~~~~~~~~~~~~/\~~~~~~~~~~~~~~/\~~ (CGM)  |
| 1000 |   ░█     ░█      ░█      ░█            | |   _/  \___/‾\______/  \____/‾‾\____/    (HR)    |
|      +----------------------------------------+ |   +-------------------------------------------+ |
|        Mon  Tue  Wed  Thu  Fri  Sat  Sun      | |   00:00    06:00    12:00    18:00    24:00     |
+-----------------------------------------------+ +-------------------------------------------------+

+---------------------------------------------------------------------------------------------------+
| TODAY'S MEAL LOG (Synced from Android App)                      [Copy Yesterday's Dinner] [+ Log] |
| Meal           Item                           Source      Calories    Protein    Carbs      Fat   |
| Breakfast 7:45 Greek Yogurt & Whey (1 bowl)   Combo       340 kcal     36 g      28 g       8 g   |
| Lunch    12:30 Chicken Breast Salad (380g)    1-Tap       460 kcal     48 g      34 g      14 g   |
| Lunch    12:30 7-Eleven Onigiri (1 piece)     OCR JP      185 kcal      6 g      37 g     1.5 g   |
+---------------------------------------------------------------------------------------------------+
```

### 3.2 Key Desktop Capabilities
- **Goal Settings Drawer/Popover:** Configure `goal_type`, `target_rate_kg_per_week`, optional `target_body_fat_pct`, daily `target_kcal`, `target_protein_g`, and `workout_eatback_pct` (`0%` / `50%`).
- **Calorie Balance & Multi-Day Trends (`7D` / `30D` / `90D`):** Grouped ECharts bars comparing daily intake (goal-polarity colored) against watch activity/TDEE burn with a dashed fixed-budget reference line, plus macro split trends.
- **24h Timeline Meal Markers:** Vertical timestamped meal pins (`HH:MM · kcal`, hover shows macros & items) overlaid onto the synchronized 24h Heart Rate, Sleep, and optional **CGM / finger-prick Blood Glucose** chart.
- **Food Library & Combos Manager:** Desktop table to edit/merge `food_items`, curate saved `meal_combos`, and review cached Open Food Facts / OCR items.
