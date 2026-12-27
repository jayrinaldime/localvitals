# Story 27.2: Room High-Res Sync &amp; `0x2A37` 1 Hz Live Cardio HR

**Status:** `[x]` Completed  
**Scope:** `android_app/`, `core/src/core/sync/mobile.py`

## Goal
Extend Android Room persistence and bidirectional mobile sync for Helio Strap's high-resolution and new biometric tables, and support standard BLE Heart Rate Service (`0x2A37`) 1 Hz live HR streaming during Cardio workouts.

## Implementation Tasks
1. **Backend Mobile Sync (`core/src/core/sync/mobile.py`):**
   - Add additive push/pull delta blocks for `heart_rate_1m`, `skin_temperature_1m`, `sleep_respiratory_rate`, `daily_readiness_metrics`, `device_alarms`, and `devices.{driver_id, config_schema_json, sync_interval_minutes}` (keeping `heart_rate_1s_blocks` server-side / on-demand to keep mobile DB compact).
2. **Android Room Migration (`WatchDatabase`):**
   - Add corresponding Room entities, DAOs, retention pruning, and exported schema migration (`MIGRATION_N_N+1`).
   - Wire into `SyncCoordinator` push/pull handlers with `PENDING_PUSH` / `SYNCED` tracking.
3. **Standard BLE `0x2A37` Live Cardio HR (`WorkoutBleSessionController` / `WorkoutBleForegroundService`):**
   - Detect `device.driverId == "zepp_helio_strap"` and subscribe to `00002a37-0000-1000-8000-00805f9b34fb` (standard BLE HRS 1 Hz + RR intervals) instead of `HK13`'s `0x77`/`0x78` commands, feeding the same `HrZoneCalculator`, `ZoneDriftMonitor`, and `workout_hr_samples` pipeline.

## Automated Unit Test &amp; Lint Criteria
- Backend `pytest` tests for additive mobile sync push/pull and backwards compatibility with older Android clients.
- Android Room migration test + `WorkoutBleSessionController` tests covering both `Hk13` (`0x77`/`0x78`) and `ZeppHelio` (`0x2A37`) cardio sessions.
- `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` &amp; `uv run pytest core/ web_dashboard/`.

## Evidence &amp; Artifacts
- [`artifacts/story-27.2-room-sync-and-2a37-verification.md`](./artifacts/story-27.2-room-sync-and-2a37-verification.md)
