# Feature: Bluetooth Smart Body Tape Measure (Renpho `R-Y002` Integration)

> **Status:** Spec Finalized (Hardware BLE Protocol Verified in [`docs/renpho_ry002_spec.md`](../docs/renpho_ry002_spec.md))  
> **Target Components:** `core/` (shared DB + analytics + mobile sync) + `android_app/` (primary live BLE capture, Room `v5`, Body UI & Settings) + `web_dashboard/` (`/body` progress, recomp charts, editing & API) + `cli/` (`watchctl`) + `watch-health` skill *(Live BLE capture is Android-only for MVP; Web supports full viewing, analytics, and manual creation/editing)*  
> **Related Roadmap:** [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) · [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) · [`ble_body_weight_scale.md`](./ble_body_weight_scale.md) · [`device_digital_twin_architecture.md`](./device_digital_twin_architecture.md) · [`measurement_reminders.md`](./measurement_reminders.md)

---

## Problem Statement

Logging body circumferences (neck, shoulders, chest, waist, abdomen, hips, biceps, thighs, calves, and custom slots) manually is tedious and error-prone, and the physical LCD on the **Renpho `R-Y002`** smart tape measure is difficult to read while wrapped around your body. We now have a verified clean-room BLE protocol for `R-Y002` ([`docs/renpho_ry002_spec.md`](../docs/renpho_ry002_spec.md)) and need a frictionless, zero-bloat integration across `android_app/`, `web_dashboard/`, `core/`, and `watch-health` so users can capture live measurements effortlessly on their phone and track body composition changes over time.

---

## Verified Hardware Protocol (`R-Y002` V2 / FW `5.0`)

Documented in [`docs/renpho_ry002_spec.md`](../docs/renpho_ry002_spec.md) and verified via [`scripts/renpho_tape_proto.py`](../scripts/renpho_tape_proto.py):

- **Advertisement & GATT:** Local name `R-Y002`, Company ID `0x1A10` (carries 6-byte MAC, HW `1`, FW `5`), Vendor Service `00001a10-...` (`0x1A11` Write, `0x1A12` Notify). **No BLE SMP bonding required.**
- **Framing:** Big-endian `55 AA <cmd:u8> <len:u16_be> <payload> <checksum:u8>` where `checksum = sum(bytes[0..-1]) & 0xFF`.
- **12 Standard Hardware Parts (`1..12`):** `neck`, `shoulder`, `right_arm` (Right Biceps), `left_arm` (Left Biceps), `chest`, `waist`, `abdomen`, `hip`, `right_thigh`, `left_thigh`, `right_calf`, `left_calf`, plus **6 App-Side Custom Slots (`13..18`, `custom_1`–`custom_6`)** (no hardware LEDs).
- **Live Capture & Hardware Controls:**
  - `0x14` live notification streams `raw_value / 100.0` (always `cm`; `0x91` unit command is ignored by `R-Y002` V2, so `cm → in` is converted in software as `cm / 2.54`).
  - `action=1` (**Save**) and `action=2` (**Save All**) repeat in ~5-frame bursts — debounce via `0 → 1` / `0 → 2` edge triggers. Treat `action=2` strictly as a session-commit trigger (ignoring its potentially stale `raw_value`).
  - `0x10` notifies physical part cycling on the tape; `switch=1` in `0x14` signals imminent graceful sleep/power-off.
  - **Direct LED Jump via Single-Bit `0x93`:** Sending `0x93` (`mode=1`, `1 << (part_code - 1)`) immediately switches the tape's 3D LED indicator to that exact standard body part.
- **Multi-User Attribution:** Because `R-Y002` has no onboard user slots, LocalVitals uses **online live capture** scoped to the active profile. If `0x17` reports `offline_count > 0` on connect, prompt explicitly (*"Import to [Profile] or Discard?"*) rather than silently auto-importing.

---

## Shared Data Model & Sync (`core/` + Room `v5`)

1. **`body_measurement_sessions`** (`client_uuid`, `user_id`, `measured_ts_utc`, `local_date`, `source` = `ble_tape_measure` | `manual`, `source_device_mac`, `notes`, `updated_utc`, `deleted_utc`): Groups all circumferences recorded in one check-in.
2. **`body_measurements`** (`client_uuid`, `session_client_uuid`, `user_id`, `part_key` = `neck..left_calf` | `custom_1..custom_6`, `value_cm` canonical metric, `source`, `updated_utc`, `deleted_utc`): One normalized row per measured part.
3. **Profile Unit & Custom Part Preferences:**
   - Add independent per-profile unit preferences on `users` (`UserProfileEntity` on Android): `weight_unit` (`"kg" | "lb"`), `height_unit` (`"cm" | "ft_in"`), and `tape_unit` (`"cm" | "in"`), defaulting from `unit_system` for backwards compatibility, so users can mix units freely while always storing canonical metric (`kg` / `cm`) losslessly.
   - Store optional per-profile labels for `custom_1`–`custom_6` (e.g., *Head*, *Left Forearm*, *Right Forearm*, *Wrist*, *Ankle*) and per-profile **measurement filter presets** (e.g., `Arm Day`, `Core`) so custom parts and presets persist per user.
4. **Bidirectional Mobile Sync:** Include `body_measurement_sessions` and `body_measurements` (with `deleted_utc` tombstones and LWW `updated_utc`) in `POST /api/v1/sync/mobile/push` and `GET /api/v1/sync/mobile/pull`, and include them in `get_sync_version_token` and `EXPORTABLE_TABLES`.

---

## Android UX & Settings Design (`android_app/`)

1. **`Body` Tab (`BodyLogsContent.kt`):**
   - **Circular `+` FAB Speed Dial** anchored bottom-right above `FloatingNavPill`: expands into **Body Measurement**, **Weight**, and **Height**, removing inline log buttons from `BodySummaryCard` and keeping all summary cards clean and read-only.
   - **Compact 2-Column `BodyMeasurementsCard`** placed right below `ScaleCompositionCard`:
     - States the profile unit once in the header (`Body Measurements (in)` or `(cm)`).
     - Displays only logged parts in a compact 2-column grid with `tnum` values and range-aware deltas driven by the top-level unified range bar (`1D`/`30D`/`90D`/`1Y`/`All`), pairing Left/Right limbs side-by-side (`L Biceps | R Biceps`, `L Thigh | R Thigh`, `L Calf | R Calf`) for instant symmetry checks, plus a footer row for `WHtR` and `WHR`.
     - Tapping `Details →` opens `TapeDetailModalSheet` (mirroring `ScaleDetailModalSheet`) with a finger-scrubbable per-part trend chart (`30D`/`90D`/`1Y`/`All`, with L/R limbs plotted as 2 lines), `Min`/`Max`/`Start` stats, derived ratios (`WHtR`, `WHR`), and limb symmetry.
   - **`Recent Entries`:** Add **`Tape`** as a 3rd `FilterChip` alongside `Weight` and `Height`; tapping a dated session row opens `TapeSessionDetailSheet` (2-column session snapshot, source/sync badges, notes, **`Delete`**, and **`Edit Session`** which re-opens `WatchRoute.TapeCapture` pre-filled with that date's values).
2. **Tap-to-Measure Screen (`WatchRoute.TapeCapture` — Lightweight Preset Filters & Auto-Detect Tape):**
   - **Lightweight Preset Chips (`[ All ] [ Arm Day ] [ Core ] [ + ]`):** Simply filter which body parts appear in the upper 2-column grid (e.g., `Arm Day` shows just `L/R Biceps` + optional forearms after the gym; `All` shows all 12 standard parts + active custom parts for monthly check-ins). Tapping **`+`** opens a quick bottom sheet to name a preset and tap-to-toggle its parts (long-press a custom chip to edit/delete). Switching presets mid-session preserves already-locked values.
   - **Upper Half (Scrollable 2-Column Grid):** Shows the active preset's body parts with **current-session values only** (`—` until captured, `✓` once locked; no past-value or delta clutter during measurement).
   - **Tap Any Part → Instant `0x93` LED Jump:** Tapping a cell (e.g., `Abdomen`) highlights it and immediately sends single-bit `0x93` so the tape's 3D LED switches to that exact part. Physical tape part cycling (`0x10`) also syncs the highlighted cell.
   - **Lower Half (Docked Auto-Detect Panel):**
     - **When `R-Y002` is not detected / off:** Immediately ready in **Manual mode** using a **horizontal scrollable tape-ruler dial** (`0.1 in` / `0.1 cm` ticks with subtle haptic detents, pre-positioned near the last logged value for that part, tap-the-number keyboard fallback so the soft keyboard never covers the upper 2-column grid, and the same **`[ Lock Reading ✓ ]`** button), while passively scanning for any awake `R-Y002` (`0x1A10`).
     - **When `R-Y002` turns on:** Auto-connects and switches into a **high-visibility `64sp+` `tnum` live remote display** paired with the **same horizontal tape-ruler dial in read-only animated mode** (gliding smoothly with incoming `0x14` readings, non-scrollable so hardware remains the sole source of truth) and a single **`[ Lock Reading ✓ ]`** button (mirroring physical tape **Save** `action=1`).
     - **`Save Session`** (or physical tape **Save All** `action=2`) commits captured parts to Room (`PENDING_PUSH`) and triggers foreground sync. Graceful fallback to Manual mode on `switch=1` sleep without losing captured values.
3. **Android Settings (`SettingsScreen.kt`):**
   - **Settings → Profile (`ProfileSettingsModal` & `Add Profile`):** Independent per-profile unit pickers (**Weight:** `kg | lb`, **Height:** `cm | ft/in`, **Body Tape:** `cm | in`) — no unit toggles on the `Body` tab or capture screen.
   - **Settings → Smart Tape Measure** (placed directly below **Watch**):
     - **Zero-Pairing Passive Status Card:** Because `R-Y002` requires no BLE bonding, there are no Pair / Test Connect / Unpair buttons—it simply shows `Visible / Nearby` (or `Last seen <date>`) and auto-connects whenever awake during `Body Measurement`.
     - `Custom Body Parts (0/6)` slot naming, `Haptic & Chime on Save` toggle, and `Offline Tape Records (0x17)` policy (`Ask Before Import` | `Ignore`).

---

## Web Dashboard, Progress Analytics & `watch-health` Skill

1. **Web `/body` (`web_dashboard/`):**
   - Add a **`Tape Measurements`** sub-view pill right beside **`Weight & Scale`** (sharing the **`1D | 30D | 90D | 1Y | All`** range bar and **`+ Log Session`** button), displaying a 4-card KPI & ratios strip, 2-column latest snapshot with range deltas, **Limb Symmetry & Proportions** bars, and full inline **Add / Edit / Delete** session support respecting `users.tape_unit` (editable in Web **Profile Settings** alongside `custom_1`–`custom_6` labels).
   - **Synchronized Correlation Charts (`echarts.connect`):** Stack **Weight & Lean Mass (Omron)** directly above **Circumference Trends (Renpho)** on a shared calendar date X-axis so hovering any date snaps the vertical crosshair and tooltips across both charts simultaneously—paired with a **"Biggest Impact"** ranked summary (e.g., *Weight `-2.1 kg` → Waist `-5.3%`, Abdomen `-3.9%`, Chest `+1.0%`*) to immediately highlight which body parts changed most.
   - **Derived Physique & Health Ratios (`core.queries.body`):** **Waist-to-Height Ratio (WHtR)**, **Waist-to-Hip Ratio (WHR)**, **Chest/Shoulder-to-Waist Ratio**, **Left/Right Limb Symmetry** (`R - L`), and **U.S. Navy Body Fat %** estimate (cross-check alongside Omron BIA).
   - **Clean Domain Separation & Theme Parity:** `/body` stays strictly focused on physical body measurements (Weight, Height, Scale Composition, Tape); cross-domain **Fuel (Diet) × Output (Workouts/Active Burn) → Body** correlation belongs on `/trends` and today's quick net balance snapshot on `/overview`. All Web `/body` components and ECharts instances must use semantic CSS tokens (`viz-card`, `viz-pill`, `--bg-surface`/`--bg-elevated`/`--border-subtle`/`--text-primary`) for first-class **Dark & Light Mode** parity.
   - **Future 3D Body Feed:** Dated `body_measurement_sessions` directly drive [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) (3rd `3D Body` pill: Before/After, Ghost Overlay, Timeline Morph).
2. **`watch-health` Skill & CLI (`cli/`):**
   - Expose latest circumferences, 30D/90D deltas, WHtR/WHR, and limb symmetry in `GET /api/v1/health-report` and `watch_api.py body measurements`.
   - Add `watchctl body tape list|add|delete` for CLI inspection and manual entry.

---

## Phased Implementation Plan

- [ ] **Phase 1 — Core Schema, Derived Analytics, REST API & Mobile Sync (`core/`, `web_dashboard/backend/`):**
  - Add `body_measurement_sessions`, `body_measurements`, `users.tape_unit`, and custom slot labels in `core/src/core/db/models.py` + `ensure_schema_v2`.
  - Add `core.queries.body` circumference summary, range deltas, WHtR/WHR, limb symmetry, and U.S. Navy BF% analytics; expose in `build_health_report()`.
  - Add `/api/v1/body/measurements/*` CRUD endpoints and extend `/api/v1/sync/mobile/{push,pull}`.
- [ ] **Phase 2 — Android `R-Y002` BLE Driver, Room `v5`, Body UI & Settings (`android_app/`):**
  - Pure-Kotlin `ble/protocol/RenphoTapeCodecs.kt` (`0x14`, `0x10`, `0x17`, `0x96`, `0x93` builder) + `FakeTapeSimulator` + golden hex tests.
  - Room `v5` (`MIGRATION_4_5`), `BodyMeasurementSyncHandler`, Profile `tape_unit` selector, and `Settings → Smart Tape Measure`.
  - Circular `+` FAB Speed Dial on `BodyLogsContent.kt`, 2-column `BodyMeasurementsCard`, `TapeDetailModalSheet`, `Tape` filter chip in `Recent Entries`, and `WatchRoute.TapeCapture` (upper 2-column grid + lower `64sp+` auto-detect Live/Manual dock).
- [ ] **Phase 3 — Web `/body` Analytics, Editing, CLI & `watch-health` (`web_dashboard/`, `cli/`, `skills/watch-health/`):**
  - Web `/body` `Tape Measurements` sub-tab (`1D`/`30D`/`90D`/`1Y`/`All`): 4-card ratios strip, 2-column snapshot + limb symmetry card, synchronized Weight & Lean Mass + Circumference Trends (`echarts.connect`) + Biggest Impact summary, session create/edit/delete modal, and Web Profile `tape_unit` + `custom_1..6` editing.
  - `watchctl body tape` CLI commands and `watch-health` skill updates.
- [ ] **Phase 4 — 3D Body Visualization Integration (Separate Milestone):**
  - Connect `prototype/body-3d-visualization` to real `body_measurement_sessions` for Before/After and Ghost Silhouette progress views.
