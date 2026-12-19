# Story 3.4: Web `/body` `Tape Measurements` Sub-Tab, `watchctl body tape` CLI & `watch-health` Skill

**Epic:** [Epic 3 — Bluetooth Smart Body Tape Measure (Renpho `R-Y002`)](./README.md)  
**Scope:** `web_dashboard/frontend/`, `cli/`, `skills/watch-health/`  
**Status:** `Completed`

## Scope
Deliver the Web `/body` **`Tape Measurements`** sub-tab (matching the finalized Web mock-up with synchronized `echarts.connect` Weight/Lean Mass + Circumference Trends, Biggest Impact ranking, 2-column snapshot + Limb Symmetry, draft-protected Create/Edit Session modal, Web Profile `custom_1..6` editor, and strict **Dark & Light Mode** semantic theme parity), plus `watchctl body tape` CLI commands and `watch-health` skill integration.

## Tasks
- [x] **Web `/body` `Tape Measurements` Sub-Tab (`web_dashboard/frontend/`):**
  - Wire **`Tape Measurements`** pill right beside **`Weight & Scale`** (sharing `1D | 30D | 90D | 1Y | All` range bar + **`+ Log Session`** button).
  - Build **4-Card KPI & Ratios Strip:** `Latest Waist` (with range delta), `WHtR` (with Healthy/Action pill), `WHR`, and `U.S. Navy Est. BF %` (cross-checked beside Omron BIA).
  - Build 2-column **Latest Measurements** snapshot (with `1D..All` deltas in `users.tape_unit`) alongside **Limb Symmetry & Proportions** (`L/R Biceps`, `L/R Thighs`, `L/R Calves` diff bars + `Chest / Waist` ratio).
  - Stack synchronized **`echarts.connect("body-tape-sync")`** charts: **Weight & Lean Mass (Omron)** directly above **Circumference Trends (Renpho)** with group filters (`Core | Upper | Lower | Custom | All`) on a shared date axis so hovering any date snaps crosshairs/tooltips across both, paired with the **"Biggest Impact"** ranked `%` & absolute delta strip.
  - Build **Sessions History Table** + draft-protected **Create / Edit Session Modal** (2-column part inputs in `users.tape_unit`, date/time, notes, delete) and add **`Custom Tape Parts (0/6)`** editing to `ProfileModal.tsx`.
  - Enforce the **Dark & Light Mode Theme Contract** (`.viz-card`, `.viz-pill`, CSS variables, theme-aware ECharts tooltips/axes, zero raw dark-only `bg-slate-900/60` or `bg-slate-950/*`).
- [x] **CLI (`cli/`):**
  - Add `watchctl body tape list`, `watchctl body tape add` (manual session entry respecting profile unit), and `watchctl body tape delete` with unit tests.
- [x] **`watch-health` Skill (`skills/watch-health/`):**
  - Add `watch_api.py body measurements` (list/summary/add/delete) and update `SKILL.md` + `references/watch_reference.md` so the AI health advisor incorporates circumferences, WHtR/WHR, limb symmetry, and Biggest Impact trends.
- [x] **Verification Gate:**
  - Pass `uv run pytest cli/ web_dashboard/`, `npm run build` (`tsc --noEmit && vite build`), Biome lint, and visually verify **both Dark Mode and Light Mode** on `/body` (`Tape Measurements`).

## Acceptance Criteria
- Hovering any date on the Web Weight/Lean Mass chart synchronizes crosshair & tooltip with the Circumference Trends chart, and Biggest Impact highlights which body parts changed most.
- Sessions created/edited/deleted on Web sync cleanly with Android and respect `users.tape_unit` (`cm` or `in`) and `custom_1..6` labels.
- Dark Mode and Light Mode render with crisp contrast and zero theme defects.
- `watchctl body tape` and `watch_api.py body measurements` work end-to-end.

## Evidence & Artifacts
- [`story-3.4-backend-cli-tests.log`](./artifacts/story-3.4-backend-cli-tests.log) — `uv run pytest core/tests/ web_dashboard/backend/tests/ cli/tests/` + Web `npm run build` (`tsc --noEmit && vite build`) & Biome check green.
