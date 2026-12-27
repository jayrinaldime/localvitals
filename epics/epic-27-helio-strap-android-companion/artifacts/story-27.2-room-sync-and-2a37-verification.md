# Story 27.2 Verification Evidence

- Date: 2026-12-28
- Components: `core/src/core/sync/mobile.py`, `android_app/`
- Backend mobile sync additions (additive, backwards-compatible):
  - `MobileAssignedWatch`: added `driver_id`, `config_schema_json`, `sync_interval_minutes`
  - `MobileTelemetryPush` & `MobileSyncPullResponse`: added `heart_rate_1m`, `skin_temperature_1m`, `sleep_respiratory_rate`, `daily_readiness_metrics`, `device_alarms` (keeping `heart_rate_1s_blocks` server-side)
  - Verification: `uv run ruff check core/src/core/sync/mobile.py`, `uv run black --check core/src/core/sync/mobile.py`, `uv run mypy core/src/core/sync/mobile.py`, `uv run pytest core/ web_dashboard/ -q -k "mobile"` (7/7 passed)
- Android Room `v7 → v8` migration & sync:
  - Added `driver_id`, `config_schema_json`, `sync_interval_minutes` to `DeviceEntity`
  - Added `HelioTelemetryEntities.kt` (`HeartRate1mEntity`, `SkinTemperature1mEntity`, `SleepRespiratoryRateEntity`, `DailyReadinessMetricEntity`, `DeviceAlarmEntity`) & `HelioTelemetryDao.kt`
  - Added `MIGRATION_7_8` in `WatchDatabase.kt` (`version = 8`) & retention pruning in `RetentionDao.kt`
  - Added `MobileHelioDtos.kt` & `HelioSyncHandler.kt`, wired into `SyncCoordinator.kt`
- Live Cardio BLE HRS `0x2A37`:
  - Added `zepp_helio_strap` branch in `WorkoutBleSessionController.kt` subscribing to `00002a37-0000-1000-8000-00805f9b34fb` (decoding BPM + RR intervals via `GdspCodecs.decodeBleHeartRate0x2A37`)
  - Unit tests: `HelioMigrationAndHrsTest.kt` + `ZeppProtocolTest.kt`
