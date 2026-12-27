# Story 25.2: Full-Stream Helio Strap Ingestion &amp; Auto-Workout Import

**Status:** `[x]` Completed  
**Scope:** `core/`

## Goal
Extend `ZeppHelioStrapDriver` to decode and persist all remaining high-resolution and new-domain GDSP streams (including auto-detected workouts, vibration alarms, and biometric profile sync) alongside canonical rollups.

## Implementation Tasks
1. **Extended Stream Decoders (`core/src/core/ble/zepp/decoders.py`):**
   - Add decoders for `0x55` (`iwdc_sport_record`), `0x57` (`sechrv2` 300s 1 Hz blocks), `0x2E` (`all_day_wrist_temperature`), `0x38`/`0x39` (respiratory rate), `0x26`/`0x27`/`0x4A` (OSA), `0x3A` (RHR), `0x3D` (daily max HR), `0x0D` (PAI v5 `102 B`), `0x58` (`today_activity_extended` `12 B/min`), `0x11` (AFib `5 B/rec`), `0x05`/`0x06` (TLV `"psmh"` + `0x08` 1 Hz HR)/`0x3B` (`SportEffectMessage` Protobuf)/`0x46` (recovery HR), and Channel Mod `73` (`0x08` `ReadinessScore` `41 B/rec`).
2. **Full-Fidelity Persistence (`core/src/core/ble/zepp/driver.py`):**
   - Write 1m/1s HR, 1m activity/wear, 5m SpO2, 1m stress, 1m skin temp, respiratory rate, and daily readiness metrics while continuing to populate canonical tables.
   - Surface AFib (`0x11`) and OSA anomaly events into `device_alerts`.
3. **Auto-Detected Workout Import:**
   - Map `0x05` + `0x06` + `0x3B` + `0x46` into `workout_sessions` + `workout_hr_samples` (`source = 'ble_wearable'`), deduplicating against overlapping phone-logged workouts (time-window overlap check).
4. **Alarms &amp; Biometric Profile Sync (`core/src/core/ble/zepp/controls.py`):**
   - Reconcile `device_alarms` against `AlarmModule` (Mod `15`: `0x09` list, `0x03` add, `0x07` modify, `0x05` delete, `0x0B` clear) and push user profile updates (`birth_date`, `sex`, `height_cm`, latest `weight_kg` × `200`) via `UserInfoModule` (Mod `23`: `0x03` read / `0x01` write bitmask) when changed.

## Automated Unit Test &amp; Lint Criteria
- Golden fixture tests for every new decoder and auto-workout deduplication (overlap vs. distinct session).
- `HelioStrapVirtualTwin` full-stream sync test verifying both canonical and high-res tables populate idempotently.
- `uv run pytest core/ && uv run ruff check core/ && uv run black --check core/ && uv run mypy core/`.

## Evidence &amp; Artifacts
- [`artifacts/story-25.1-25.3-verification.txt`](./artifacts/story-25.1-25.3-verification.txt) — Full-stream golden decoder tests, `HelioStrapVirtualTwin` E2E ingest, auto-workout deduplication, Mod `15` alarms, Mod `23` biometrics, and Mod `73` readiness verification log.
