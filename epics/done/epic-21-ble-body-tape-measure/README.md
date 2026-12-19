# Epic 3: Bluetooth Smart Body Tape Measure (Renpho `R-Y002`)

**Status:** `Completed`

## Goal
Integrate the **Renpho `R-Y002` (V2 / FW `5.0`)** zero-pairing Bluetooth smart body tape measure end-to-end across **Core/Backend**, **Android (`android_app/`)**, **Web (`web_dashboard/`)**, **CLI (`cli/`)**, and **`watch-health` skill** — enabling effortless live tap-to-measure BLE capture on Android (with instant single-bit `0x93` 3D LED jumping, lightweight preset filter chips, `64sp+` remote display, and shared live/manual horizontal `TapeRulerDial`), full viewing/editing and synchronized Weight × Circumference progress correlation on Web `/body` (`Tape Measurements` sub-tab, Dark & Light Mode safe), and bidirectional offline-first sync.

> **Finalized Specs:** [`roadmap/ble_body_tape_measure.md`](../../roadmap/done/ble_body_tape_measure.md) · [`docs/renpho_ry002_spec.md`](../../docs/renpho_ry002_spec.md)  
> **Builds On:** [Epic 20 (Story 2.1)](../epic-20-omron-scale-ui-redesign/story-2.1-profile-units-and-omron-rating-codes.md) for per-profile `users.tape_unit` (`cm` | `in`) and unified `/body` shell.

## Story Dependency Flow

```mermaid
flowchart LR
    S1["Story 3.1<br/>Core Schema, Analytics, API &amp; Sync"] --> S2["Story 3.2<br/>Android R-Y002 BLE, Room v5 &amp; Settings"]
    S2 --> S3["Story 3.3<br/>Android Body Tab &amp; Tap-to-Measure UI"]
    S1 --> S4["Story 3.4<br/>Web Tape Tab, CLI &amp; watch-health"]
```

## Stories

| Story | Scope | Title | Status |
| --- | --- | --- | --- |
| [Story 3.1](./story-3.1-core-schema-analytics-api-and-sync.md) | `core/`, `web_dashboard/backend/` | Core Tape Schema, Derived Ratios &amp; Biggest Impact Analytics, CRUD API &amp; Mobile Sync | `[x]` Completed |
| [Story 3.2](./story-3.2-android-ry002-ble-driver-and-room-v5.md) | `android_app/` | Pure-Kotlin `R-Y002` BLE Codecs &amp; Simulator, Room `v5`, Sync Handler &amp; Settings → Smart Tape Measure | `[x]` Completed |
| [Story 3.3](./story-3.3-android-tape-capture-and-body-ui.md) | `android_app/` | Android Circular `+` FAB Speed Dial, 2-Column `BodyMeasurementsCard`, Detail Sheets &amp; `WatchRoute.TapeCapture` | `[x]` Completed |
| [Story 3.4](./story-3.4-web-tape-tab-cli-and-skill.md) | `web_dashboard/`, `cli/`, `skills/watch-health/` | Web `/body` `Tape Measurements` Sub-Tab (`echarts.connect`, Dark/Light Parity), `watchctl body tape` &amp; `watch-health` | `[x]` Completed |

## Automated Verification Gate
- **Backend/Core:** `uv run pytest core/ web_dashboard/backend/ cli/`, `uv run ruff check .`, `uv run black --check .`, `uv run mypy`.
- **Android:** Local JDK 21 + Android SDK `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` (including pure-Kotlin `RenphoTapeCodecs` golden hex tests & `FakeTapeSimulator`).
- **Web Frontend:** `npm run build` (`tsc --noEmit && vite build`), Biome lint, and visual verification in **both Dark Mode and Light Mode**.
