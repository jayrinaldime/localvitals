# Story 12.1: `HK13_XXXX` Live `0x77`/`0x78` Hardware Verification & Pure-Kotlin BLE Protocol (`core/` + `android_app/ble/`)

**Epic:** [Epic 12 — Workout Core Schema, `0x77`/`0x78` BLE Protocol & Offline Data Layer](./README.md)  
**Status:** `Todo`

## Scope
Run Phase 0 live hardware verification on `HK13_XXXX` for app-controlled workouts (`0x77` control + `0x78` big-endian telemetry pushes) and implement pure-Kotlin protocol builders/parsers + `FakeWatchSimulator` support in `android_app/` (and Python codec parity in `core/src/core/protocol/`).

## Tasks
- [ ] Add `0x77` (`build_workout_control(action, sport_type)`) and `0x78` (`parse_live_workout_telemetry(payload)`) codecs in `core/src/core/protocol/` with big-endian `u16`/`u24` decoding (`sportType`, `status`, `duration_sec`, `heart_rate_bpm`, `steps`, `distance_m`, `calories_cal // 1000`).
- [ ] Run Phase 0 live verification against physical `HK13_XXXX` (`0x77 [1, 7]` Running & `0x77 [1, 10]` Workout → confirm `0x78` notifications, pause `2`, resume `3`, stop `4`) and save redacted raw hex capture to `artifacts/story-12.1-hk13-0x77-0x78-capture.txt`.
- [ ] Implement pure-Kotlin `WorkoutControlCommand` (`0x77`) and `LiveWorkoutTelemetryParser` (`0x78`) in `android_app/app/src/main/java/com/watchcompanion/app/ble/protocol/` (zero `android.*` imports).
- [ ] Extend `FakeWatchSimulator` + `FakeGattTransport` to emit synthetic `0x78` workout telemetry streams (including pause/resume/stop status codes and disconnect fault injection) and cross-check golden hex vectors against `core/tests/`.

## Acceptance Criteria
- Live hardware behavior of `0x77`/`0x78` on `HK13_XXXX` is verified and documented (with fallback behavior noted if any `sportType` is unsupported).
- Python and Kotlin codecs produce byte-identical frames and pass all golden hex & `FakeWatchSimulator` JVM unit tests.

## Evidence & Artifacts
- *(To be linked upon completion)*
