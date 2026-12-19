# Story 3.3: Android Body Tab Tape UI, Circular `+` FAB Speed Dial & `WatchRoute.TapeCapture`

**Epic:** [Epic 3 — Bluetooth Smart Body Tape Measure (Renpho `R-Y002`)](./README.md)  
**Scope:** `android_app/`  
**Status:** `Completed`

## Scope
Deliver the finalized Android Body Tab tape experience (`BodyLogsContent.kt`) and the Tap-to-Measure live/manual capture screen (`WatchRoute.TapeCapture`) — including the circular `+` FAB Speed Dial, compact 2-column `BodyMeasurementsCard`, `TapeDetailModalSheet`, `Tape` history filter + `TapeSessionDetailSheet`, lightweight preset filter chips, upper 2-column tap-to-jump grid, and lower `64sp+` remote display with shared horizontal `TapeRulerDial`.

## Tasks
- [x] **`Body` Tab Integration (`BodyLogsContent.kt`):**
  - Replace any inline weight/height log buttons with a **circular Sky (`#38BDF8`) `+` FAB Speed Dial** anchored bottom-right above `FloatingNavPill` expanding into **Body Measurement**, **Weight**, and **Height**.
  - Add compact **2-column `BodyMeasurementsCard`** below `ScaleCompositionCard`: unit shown once in header (`Body Measurements (in)` / `(cm)` from `users.tape_unit`), shows only logged parts with range-aware deltas (`1D | 30D | 90D | 1Y | All`), pairs L/R limbs side-by-side (`L Biceps | R Biceps`, `L Thigh | R Thigh`, `L Calf | R Calf`), and renders `WHtR` + `WHR` footer.
  - Add **`TapeDetailModalSheet`** (tapping `Details →`): at-a-glance view with `WHtR`/`WHR` ratios, all logged parts, Core trends, and dedicated Left vs. Right limb symmetry charts (Biceps, Thighs, Calves) without filter-button clutter.
  - Add **`Tape`** as a 3rd `FilterChip` in `Recent Entries` (with `Recent Entries` header on its own line above single-line `[Weight] [Tape] [Height]` chips); tapping a session opens **`TapeSessionDetailSheet`** (2-column session snapshot, source/sync badge, notes, `Delete`, and `Edit Session` reopening `WatchRoute.TapeCapture` pre-filled).
- [x] **Shared `TapeRulerDial` Composable:**
  - Build a horizontal scrollable tape-ruler dial (`0.1 in` / `0.1 cm` ticks, fixed Sky center pointer, haptic detents in manual mode, `interactive: Boolean` flag):
    - `interactive = true` (Manual Mode): smooth swipe/fling scrolling, pre-positioned near last logged value for the active part, tap-number keyboard fallback so soft keyboard never covers the upper grid.
    - `interactive = false` (Live `R-Y002` Mode): read-only animated ruler gliding smoothly with incoming `0x14` readings (not scrollable so hardware stays the sole source of truth).
- [x] **Tap-to-Measure Screen (`WatchRoute.TapeCapture`):**
  - **Preset Filter Chips (`[ All ] [ Arm Day ] [ Core ] [ + ]`):** Filter and order which parts show in the upper 2-column grid (preserving already-locked values when switching); tapping `+` opens the ordered Preset Editor sheet (numbered **Measurement Order** panel preserving exact tap sequence + **Add Body Parts** panel; selecting a preset starts on its 1st ordered part; long-press custom chip to edit/delete).
  - **Upper Half:** Scrollable 2-column grid showing **current-session values only** (`—` or `✓ value`, plus any named `custom_1..6` with `App slot` badge), starting at `0.0` for unmeasured parts. Tapping any standard part immediately sends single-bit `0x93` to jump the tape LED; incoming `0x14` / `0x10` frames sync active part selection.
  - **Lower Half (Auto-Detect Dock) & Lifecycle:** Starts in Manual mode if `R-Y002` is off (after runtime BLE permission check); auto-connects into Live mode (`64sp+` `tnum` display + read-only `TapeRulerDial`, resetting cleanly to `0.0` on full retraction) when awake, falling back gracefully to Manual on `switch=1` sleep without losing locked values. Disconnects BLE automatically on screen exit / background (`ON_STOP`), and prompts for confirmation before discarding unsaved non-zero measurements. Identical **`[ Lock Reading ✓ ]`** button in both modes (mirroring tape `action=1`) + **`Save Session (N)`** (mirroring `action=2`).
  - **Offline `0x17` Prompt:** If `offline_count > 0` on connect and policy is `Ask Before Import`, show explicit *"Import to [Profile] or Discard?"* dialog.
  - All user-facing strings in `strings.xml` (`AD-007`).
- [x] **Tests & Local Verification Gate:**
  - Compose UI & ViewModel tests covering FAB Speed Dial, 2-column `BodyMeasurementsCard`, preset filtering, Live↔Manual auto-detect transitions via `FakeTapeSimulator`, `0x93` LED jump dispatch, and `TapeSessionDetailSheet` edit/delete.
  - Pass `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- Users can measure a full body or preset subset (e.g., `Arm Day`) in Live `R-Y002` mode or Manual ruler-dial mode, edit past sessions, and sync seamlessly with the server.
- All numeric readouts use `tabularNumerals()` and `WatchTheme.colors.*`; zero hardcoded strings or raw hex colors.
- Full Android Gradle verification gate passes cleanly.

## Evidence & Artifacts
- [`story-3.3-android-gate.log`](./artifacts/story-3.3-android-gate.log) — `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` passed cleanly (`BUILD SUCCESSFUL`).
