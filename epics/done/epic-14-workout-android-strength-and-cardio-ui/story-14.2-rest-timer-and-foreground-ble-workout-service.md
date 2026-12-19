# Story 14.2: Per-Exercise Rest Timer & Foreground BLE Workout Service (`0x77`/`0x78`, 5s HR Cadence, Reconnect & Handoff Priority)

**Epic:** [Epic 14 — Android Strength Per-Set UI & Cardio `0x77`/`0x78` Live HR UI](./README.md)  
**Status:** `Completed`

## Scope
Implement the per-exercise rest countdown timer and the Android `connectedDevice` Foreground Service managing continuous `HK13_XXXX` `0x77`/`0x78` live workout streaming so screen-off never interrupts live HR recording.

## Tasks
- [x] Implement `RestTimerController`: auto-starts countdown when a strength set is checked off using `workout_plan_items.rest_sec` (defaulting to `90s` if unset), supports `+30s` / `Skip`, and fires a gentle vibration/chime at `00:00`.
- [x] Declare `WorkoutBleForegroundService` (`foregroundServiceType="connectedDevice"`) in `AndroidManifest.xml` with ongoing notification (`"Workout Active · 148 BPM · 20:45"`) and tap-to-return deep link to the active workout screen.
- [x] Implement `WorkoutBleSessionController` (injecting `GattTransport`, `Clock`, and `BleHandoffController`):
  - Sends `0x77 [1, sportType]` on start, `0x77 [2, sportType]` on pause, `0x77 [3, sportType]` on resume, and **always** sends `0x77 [4, sportType]` in `NonCancellable` cleanup on finish/stop.
  - Subscribes to `0x78` notifications, exposes live 1 Hz `StateFlow<LiveWorkoutTelemetry>` (`bpm`, `hrZone`, `steps`, `distanceM`, `watchCaloriesKcal`, `connectionState`), and persists `WorkoutHrSampleEntity` rows into Room at **≤ 1 sample / 5 seconds** (`user_id`, `session_client_uuid`, `measured_ts_utc`, `bpm`, `hr_zone`).
  - Handles BLE disconnects gracefully: keeps workout timer running, surfaces `Reconnecting…`, and auto-reconnects with exponential backoff.
  - Grants active user-initiated workouts temporary BLE priority in `BleHandoffController` even on Home Wi-Fi, releasing ownership cleanly once `0x77 [4, sportType]` completes.
- [x] Write JVM unit tests using `FakeWatchSimulator` + `FakeGattTransport` verifying `0x77` lifecycle, 5s HR downsampling, disconnect/reconnect recovery, guaranteed `0x77 [4, sportType]` stop, and `BleHandoffController` priority release.

## Acceptance Criteria
- Locking the phone screen during a 30+ minute gym session preserves continuous `0x78` HR recording at 5s cadence without killing the BLE stream.
- Finishing or cancelling a workout always stops watch PPG cleanly.

## Evidence & Artifacts
- [`epic-14-gradle-gate.txt`](./artifacts/epic-14-gradle-gate.txt) — Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest` 204/204 passing, `lintDebug`, `assembleDebug`).
