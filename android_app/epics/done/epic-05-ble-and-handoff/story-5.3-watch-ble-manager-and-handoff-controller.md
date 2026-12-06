# Story 5.3: WatchBleManager & BleHandoffController Integration

**Epic:** [Epic 5 — Direct Android BLE (`HK13_XXXX`) & Home Wi-Fi Handoff](./README.md)  
**Status:** `Completed`

## Scope
Implement `WatchBleManager` (incremental watch history sync → Room upserts + opportunistic server push, Time Sync, Find Watch, Sensor Config reconciliation, Live `0x69`/`0x6A` stream with guaranteed stop) and integrate it with `BleHandoffController` (implemented in Story 3.1) for automatic Home Wi-Fi / LAN vs Away BLE ownership handoff.

## Tasks
- [x] Wire `BleHandoffController` (implemented in `Story 3.1`) into `WatchBleManager` and verify its full state table + location-permission-denied `1.5s` LAN probe fallback alongside BLE operations.
- [x] Implement `WatchBleManager` (`ble/WatchBleManager.kt`) taking injectable `GattTransport`, `WatchDatabase`, `SyncCoordinator`, `BleHandoffController`, and `Clock`:
  - `syncWatch(forceOverride: Boolean = false)`: respects `BleHandoffController` unless `forceOverride = true`; connects, reads `0x180A` DIS + `0x3C` capabilities + `0x03` battery, pulls incremental HR (`0x15`), Sleep (`0x27`/`0x44`), Activity (`0x43`/`0x48`), SpO2 (`0x2A`/`0x49`), Stress (`0x37`), HRV (`0x39`), **then** sends Time Sync (`0x01`) after history pull (preventing travel timezone shifts from misaligning pending intraday slots before they are downloaded), reconciles `desired_device_configs` (`0x16`/`0x2C`/`0x36`/`0x38`), writes all rows idempotently into Room with `PENDING_PUSH`, and triggers foreground `SyncCoordinator.triggerForegroundSync()` when online.
  - `findWatch()`: sends `0x50` / `0x72` vibrate command.
  - `startLiveMeasurement(type: LiveMetricType): Flow<LiveReading>`: sends `0x69(type)` and emits parsed readings; guarantees `0x6A(type)` stop in a `finally` block on Flow cancellation, completion, or error.
  - `applySensorConfig(domain, value)`: when Away, writes directly over BLE + updates Room; when At Home, writes `desired_device_configs` (`PENDING_PUSH`) for `sync_server` reconciliation.
- [x] Write JUnit 5 tests using `FakeWatchSimulator` + `FakeGattTransport` covering:
  - Full `BleHandoffController` state table + location-permission-denied LAN probe fallback.
  - Full synthetic watch sync (generating realistic HR, Sleep, Activity, SpO2, Stress, HRV, Battery, and Config packets) verifying Room ingestion, zero duplicates on repeated sync, and `PENDING_PUSH` queueing.
  - Fault recovery (bad CRC-16, transient connect timeout retry, mid-sync disconnect) without corrupting Room.
  - Live measurement stream (`HR`/`SpO2`/`Stress`/`HRV`) verifying parsed emissions and guaranteed `0x6A` stop frame on cancellation or error.
  - `syncWatch(forceOverride = false)` skips BLE when `AtHome`, while `forceOverride = true` proceeds.

## Acceptance Criteria
- All `WatchBleManager` and `BleHandoffController` unit tests pass on JVM without real BLE hardware.
- Leaving or cancelling a live measurement always dispatches `0x6A` stop.

## Evidence & Artifacts
- JUnit XML report (`WatchBleManagerTest`, 6/6 passed): [`story-5.3-watch-ble-manager-tests.xml`](./artifacts/story-5.3-watch-ble-manager-tests.xml)
- JUnit XML report (`BleHandoffControllerTest`, 6/6 passed): [`story-5.3-ble-handoff-tests.xml`](./artifacts/story-5.3-ble-handoff-tests.xml)
- Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`): [`story-5.4-gradle-verification-gate.txt`](./artifacts/story-5.4-gradle-verification-gate.txt)
