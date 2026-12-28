# Story 28.3: Wire `WatchBleManager` `driverId` Dispatch to `ZeppHelioClient`

**Status:** `[ ]` Todo  
**Scope:** `android_app/` (`WatchBleManager.kt`, `AppContainer.kt`, `ble/zepp/ZeppHelioSyncer.kt`)

## Goal
Route all `WatchBleManager` BLE operations by `device.driverId` so `zepp_helio_strap` devices execute full local BLE sync, Find Watch vibration, sensor config &amp; alarm reconciliation, user profile sync, and live `0x2A37` heart rate via `ZeppHelioClient`—while keeping `qcwireless_hk13` completely unchanged.

## Implementation Tasks
1. **Dependency Wiring (`WatchBleManagerDependencies`, `AppContainer.kt`):**
   - Inject `secureTokenStore: SecureTokenStore` into `WatchBleManagerDependencies`.
2. **Helio Sync Orchestrator (`ble/zepp/ZeppHelioSyncer.kt`):**
   - Authenticate via `ZeppHelioClient.authenticate(authKey)` (failing with a clear `MissingAuthKey` error if no key is stored in `SecureTokenStore`).
   - Read DIS / Battery (`00000006` + `0x2A19`), write Current Time (`0x2A2B`), and pull paginated GDSP streams (`0x01`, `0x13`, `0x25`, `0x2E`, `0x38`, `0x3A`, `0x3D`, `0x48`, `0x49`, `0x4A`, `0x4E`, `0x0D`, `0x11`, Mod `73`) using incremental per-stream cursors.
   - Persist both **canonical Room tables** (`heart_rate_5m`, `activity_15m`, `daily_activity_summary`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `sleep_sessions`/`sleep_segments`, `battery_readings`) and **high-res Room `v8` tables** (`heart_rate_1m`, `skin_temperature_1m`, `sleep_respiratory_rate`, `daily_readiness_metrics`) with `SyncState.PENDING_PUSH`.
   - Reconcile `desired_device_configs` via Mod `10` (`SettingsModule`), reconcile `device_alarms` via Mod `15` (`AlarmModule`), push changed profile biometrics via Mod `23` (`UserInfoModule`), and persist `config_schema_json` on `DeviceEntity`.
3. **Driver Dispatch in `WatchBleManager.kt`:**
   - `runBleSyncLocked`: dispatch `zepp_helio_strap` → `ZeppHelioSyncer`; `qcwireless_hk13` → existing `WatchProtocolClient` + `WatchBleDomainSyncer`.
   - `findWatch()`: dispatch `zepp_helio_strap` → `ZeppHelioClient.vibrateFindDevice()` (Mod `24`, encrypted).
   - `applySensorConfig()`: support dynamic Helio `HEALTH` keys (saving to `desired_device_configs` and applying immediately over BLE when away from home).
   - `startLiveMeasurement(LiveMetricType.HR)`: dispatch `zepp_helio_strap` → subscribe to standard BLE `0x2A37` (`CHAR_STD_HR_LIVE`) and emit `LiveMeasurementState.Reading`.

## Automated Unit Test &amp; Lint Criteria
- End-to-end `WatchBleManager` tests using `FakeHelioStrapSimulator` verifying auth, canonical + Room `v8` persistence, idempotent re-sync, Find Watch (Mod `24`), config/alarm reconciliation, missing-key error handling, and live `0x2A37` readings.
- All existing `FakeWatchSimulator` (`HK13_XXXX`) tests remain 100% green.
- `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-28-helio-strap-android-wiring-and-decoder-fixes/artifacts/`.)*
