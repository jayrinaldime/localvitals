# Story 2.3: Web `/body` `Weight & Scale` Redesign, `/device` Upgrade & Dark/Light Mode Theme Parity

**Epic:** [Epic 2 — Omron Smart Scale UI Redesign, Independent Profile Units & Rating Badges](./README.md)  
**Scope:** `web_dashboard/frontend/`  
**Status:** `Completed`

## Scope
Redesign the Web `/body` page (`BodyPage.tsx`), Profile modal (`ProfileModal.tsx`), and `/device` `SmartScalesCard.tsx` per the finalized Web mock-up — introducing the `Weight & Scale` sub-tab shell, synchronized `echarts.connect` Weight & Body Composition charts, 8-electrode Segmental Zones + unit-aware Derived Metrics breakdown, Omron rating badges, modal-based manual logging & Scale Weigh-In detail inspection, independent per-profile unit pickers, and strict **Dark & Light Mode** semantic theme parity.

## Tasks
- [x] **Dark & Light Mode Semantic Theme Parity (`index.css`, `EChartBox` / theme helper, `BodyPage.tsx`, `SmartScalesCard.tsx`):**
  - Eliminate all raw dark-only utility classes (`bg-slate-900/60`, `bg-slate-950/70`, `bg-slate-950/60`, `bg-slate-800`, `border-slate-800`, `border-slate-700`, `bg-emerald-900/50`, `bg-amber-900/50`) across `BodyPage.tsx` and `SmartScalesCard.tsx`, replacing them with `.viz-card`, `.viz-pill`, and CSS variables (`--bg-surface`, `--bg-elevated`, `--border-subtle`, `--text-primary`, `--text-secondary`, `--text-muted`).
  - Make all ECharts tooltips, axis lines, split lines, and labels read live CSS variables (`useTheme()` / `getComputedStyle`) so charts switch seamlessly between Dark and Light mode.
- [x] **Web Profile Independent Unit Pickers (`ProfileModal.tsx`, `OnboardingWizard.tsx`):**
  - Add 3 independent unit selectors (**Weight:** `kg | lb`, **Height:** `cm | ft/in`, **Body Tape:** `cm | in`) wired to `users.weight_unit`, `height_unit`, and `tape_unit`.
- [x] **`/body` `Weight & Scale` Redesign (`BodyPage.tsx`):**
  - Add top sub-tab switcher (`Weight & Scale` ready for Epic 3's `Tape Measurements` pill), shared `1D | 30D | 90D | 1Y | All` range selector, and `[+ Log ▾]` button opening draft-protected modals for **Log Manual Weight** (Date + Weight + optional BMI + Notes — no BF% field) and **Log Height** (removing permanent bottom forms).
  - Build 4-card KPI strip (`Latest Weight` + `Min/Med`, `Body Fat & Lean Mass` + rating pill, `BMI & Height` combining height compactly, `Visceral & BMR` + rating pill & Body Age).
  - Stack synchronized **`echarts.connect("body-scale-sync")`** charts: **Weight Trend** (with 7D Avg + Min/Max/Mean/Med) directly above **Scale Body Composition Trend** (`Body Fat & Skeletal Muscle` | `Lean vs Fat` | `Visceral` | `Segmental Zones`), with clean `1D` latest-vs-previous comparison view, `Smart Scale` source badge, and mixed `Scale + Manual` support.
  - Build 2-column **8-Electrode Segmental Zones** (`Whole Body`, `Both Arms`, `Trunk`, `Both Legs` paired `Skeletal Muscle` / `Body Fat` bars with polarity-aware rating pills & range deltas) alongside **Derived Body Metrics** (all 9 derived metrics converted to `weight_unit` `kg` or `lb`, using `Internal Fat` and `Skeletal Muscle / Body Fat` consistent with Android).
  - Upgrade History section into `[Weight & Scale | Height]` tabs with `[Scale · S1]` / `[Manual]` badges; clicking `[Scale]` opens a read-only **Weigh-In Detail Modal** (14 hardware + 9 derived + segmental + rating pills + editable Notes + Delete); clicking `[Manual]` edits Weight/BMI/Notes.
- [x] **`/device` `SmartScalesCard.tsx` Upgrade:**
  - Restyle with `.viz-card` / `.viz-pill` tokens, surface `Last synced`, `Today: X / Y attempts`, and `Cooldown / Ready` status badge, and add the per-slot **`Ignore Records Before`** date input to the Slots `1–4` table.
- [x] **Verification Gate:**
  - Pass `npm run build` (`tsc --noEmit && vite build`), Biome lint, and visually verify **both Dark Mode and Light Mode** on `/body` and `/device`.

## Acceptance Criteria
- `/body` and `/device` render with crisp contrast and zero dark-on-dark artifacts in **both Dark Mode and Light Mode** (including ECharts tooltips/axes and modals).
- Hovering any date on the Weight chart synchronizes crosshair & tooltip with the Body Composition chart.
- All 14 hardware metrics, 9 derived metrics (in `kg` or `lb`), and hardware rating badges display accurately; manual weight logging remains strictly Weight + optional BMI + Notes.
- `npm run build` and Biome checks pass with 0 errors.

## Evidence & Artifacts
- [`story-2.3-web-verification.txt`](./artifacts/story-2.3-web-verification.txt)
