# Story 3.2: Android `R-Y002` Pure-Kotlin BLE Driver, Room `v5`, Sync Handler & Settings

**Epic:** [Epic 3 — Bluetooth Smart Body Tape Measure (Renpho `R-Y002`)](./README.md)  
**Scope:** `android_app/`  
**Status:** `Completed`

## Scope
Implement the zero-pairing Renpho `R-Y002` (V2 / FW `5.0`) BLE protocol stack in 100% pure Kotlin (`ble/protocol/`), build `FakeTapeSimulator` + golden hex tests, upgrade Room to `v5` with `BodyMeasurementSyncHandler`, and add the **Settings → Smart Tape Measure** section (passive status card, `Custom Body Parts (0/6)`, `Haptic & Chime on Save`, and `Offline Tape Records (0x17)` policy).

## Tasks
- [x] **Pure-Kotlin Protocol Codecs (`ble/protocol/RenphoTapeCodecs.kt`, zero `android.*` imports):**
  - Implement big-endian `55 AA <cmd:u8> <len:u16_be> <payload> <checksum:u8>` (`checksum = sum(bytes[0..-1]) & 0xFF`) framing & parser.
  - Decode `0x14` live stream (`raw_value / 100.0` cm, `action=1` Save & `action=2` Save All `0 → 1` / `0 → 2` burst edge-trigger debouncing, `switch=1` graceful sleep detection), `0x10` physical part cycling, `0x17` offline record count/records, and `0x96` device info.
  - Build single-bit `0x93` (`mode=1`, `1 << (part_code - 1)`) LED jump command for standard parts `1..12` (never sending `0x93` for app-side `custom_1..6`).
  - Add `FakeTapeSimulator` + golden hex replay tests matching `docs/renpho_ry002_spec.md` (including ~5-frame `action=1`/`action=2` burst deduplication and `action=2` stale-value ignoring).
- [x] **Android BLE Auto-Detect Client (`ble/tape/RenphoTapeBleClient.kt`):**
  - Passive scan for `R-Y002` / Company ID `0x1A10` with **zero BLE SMP bonding**, auto-connecting to `00001a10-...` (`0x1A11` Write, `0x1A12` Notify) when awake during a capture session.
  - Emit structured `StateFlow` / `SharedFlow` events for live reading, Save (`action=1`), Save All (`action=2`), physical part change (`0x10`), sleep (`switch=1`), and `0x17` offline prompt (`offline_count > 0`).
- [x] **Room `v5` & Sync (`data/local/`, `data/sync/`):**
  - Add `BodyMeasurementSessionEntity`, `BodyMeasurementEntity`, custom part labels, and per-profile measurement filter presets with `MIGRATION_4_5` and exported `5.json`.
  - Implement `BodyMeasurementSyncHandler` wired into `SyncCoordinator` (`PENDING_PUSH`, `deleted_utc` tombstones, LWW merge) and `RetentionPruner` (never pruning `PENDING_PUSH`).
- [x] **`Settings → Smart Tape Measure` (`SettingsScreen.kt`):**
  - Add section directly below `Watch` / `Smart Scale` with zero-pairing passive status card (`Visible / Nearby` or `Last seen <date>`, no Pair/Test Connect/Unpair buttons), `Custom Body Parts (0/6)` editor sheet, `Haptic & Chime on Save` toggle, and `Offline Tape Records (0x17)` selector (`Ask Before Import` | `Ignore`).
  - All user-facing strings in `strings.xml` (`AD-007`).

## Acceptance Criteria
- Pure-Kotlin `RenphoTapeCodecs` passes golden hex tests with zero `android.*` imports, verifying burst debouncing (`action=1`/`action=2`), single-bit `0x93` masks, and `switch=1` sleep handling.
- Room `MIGRATION_4_5` passes schema migration tests and `BodyMeasurementSyncHandler` passes `MockWebServer` push/pull contract tests.
- `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` passes cleanly.

## Evidence & Artifacts
- `RenphoTapeCodecsTest` & `TapeDaoAndSyncTest` passed via `./gradlew testDebugUnitTest` (Room `v7` `MIGRATION_6_7` exported `7.json`, full Android Gradle gate run at end of Story 3.3).
