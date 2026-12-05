# Story 5.2: Serialized Android BluetoothGatt Coroutine Transport

**Epic:** [Epic 5 — Direct Android BLE (`HK13_XXXX`) & Home Wi-Fi Handoff](./README.md)  
**Status:** `Completed`

## Scope
Build a clean, race-free native Android `BluetoothGatt` coroutine transport (`ble/transport/`) leveraging modern Android 13+/API 35+ callbacks behind a `GattTransport` interface so higher-level watch logic is 100% unit-testable with a fake transport.

## Tasks
- [x] Define `GattTransport` interface (`connect`, `disconnect`, `readCharacteristic`, `writeCharacteristic`, `enableNotifications`, `notifications: SharedFlow<GattNotification>`, `connectionState: StateFlow<GattConnectionState>`).
- [x] Implement `AndroidGattTransport` using native `android.bluetooth.BluetoothGatt`:
  - Serialize every GATT operation (discoverServices, requestMtu, read, write, writeDescriptor) through a single `Mutex` + `CompletableDeferred` queue so two GATT operations are never in-flight simultaneously.
  - Use modern API 33+/35+ non-deprecated `writeCharacteristic(char, byteArray, writeType)`, `writeDescriptor(desc, byteArray)`, and `onCharacteristicChanged(gatt, char, byteArray)` callbacks.
  - Always connect using `BluetoothDevice.TRANSPORT_LE` (avoids `status = 133` on dual-mode watches) and enforce `20s` connect timeout + 1 automatic retry on transient connect failure (matching `D-012`), plus `500ms` post-connect delay before `discoverServices()`.
  - Negotiate MTU and enable CCCD (`0x2902`) notifications on `6e400003` and `de5bf729`.
  - On disconnect, call `gatt.disconnect()` and await `onConnectionStateChange(STATE_DISCONNECTED)` (with a short fallback timeout) before calling `gatt.close()` so Android GATT client slots are never leaked; always rethrow `CancellationException`.
- [x] Implement `BleScanner` (`ble/transport/BleScanner.kt`) wrapping `BluetoothLeScanner` to discover nearby `HK13` / QCWireless advertising devices (filtering by `6e40fff0` service UUID or device name) as a cold `Flow<ScannedWatch>`.
- [x] Implement `FakeGattTransport` + `FakeWatchSimulator` in `src/test/` (shared test fixture):
  - Generates valid synthetic `HK13_XXXX` 16-byte checksummed frames and MTU-chunked `0xBC` BigData CRC-16/MODBUS streams for Battery (`0x03`), DIS (`0x180A`), Capabilities (`0x3C`), 5m HR (`0x15`), Sleep/Naps (`0x27`/`0x44`), 15m Activity (`0x43`/`0x48`), Hourly/Manual SpO2 (`0x2A`/`0x49`), 30m Stress (`0x37`), 30m HRV (`0x39`), Sensor Configs (`0x16`/`0x2C`/`0x36`/`0x38`), Find Watch (`0x50`/`0x72`), and Live `0x69`/`0x6A` telemetry streams.
  - Supports deterministic fault injection (bad checksum, bad CRC-16, `0x80` error response, connect timeout, mid-transfer disconnect, arbitrary MTU fragmentation).
- [x] Write JUnit 5 unit tests for the serialized operation queue (concurrent callers execute strictly sequentially, timeout fails pending deferred cleanly, disconnect cancels in-flight operations without hanging).

## Acceptance Criteria
- Zero deprecated pre-API 33 `BluetoothGatt` methods are used (`lintDebug` clean).
- Serialized queue unit tests pass deterministically with `StandardTestDispatcher`.

## Evidence & Artifacts
- JUnit XML report (`AndroidGattTransportQueueTest`, 4/4 passed): [`story-5.2-gatt-transport-queue-tests.xml`](./artifacts/story-5.2-gatt-transport-queue-tests.xml)
- Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`): [`story-5.4-gradle-verification-gate.txt`](./artifacts/story-5.4-gradle-verification-gate.txt)
