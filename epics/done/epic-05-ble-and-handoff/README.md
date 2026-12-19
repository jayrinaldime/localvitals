# Epic 5: Direct Android BLE (`HK13_XXXX`) & Home Wi-Fi Handoff

**Status:** `Completed`

## Goal
Implement direct Android Bluetooth Low Energy communication with the `HK13_XXXX` smartwatch using a pure Kotlin protocol layer verified against `core/tests/` golden hex vectors, a serialized native `BluetoothGatt` coroutine transport (`minSdk = 35`), `WatchBleManager` (incremental history sync, Find Watch, Time Sync, Sensor Config reconciliation, Live `0x69`/`0x6A` measurements) integrated with `BleHandoffController` (implemented in Story 3.1), and the complete `Watch` tab UI.

## Storyboard — `Watch` Tab & BLE Handoff States

```mermaid
flowchart TD
    W["Watch Tab"] --> P{"Watch Paired?"}
    P -->|"No"| E["Empty State: No Watch Connected<br/>[Scan for HK13 Watch] (API 35+ BLE Perms)"]
    E -->|"Scan & Pair"| H
    P -->|"Yes"| H{"BleHandoffController<br/>Home Wi-Fi or LAN 1.5s Probe?"}
    H -->|"At Home"| HOME["● Home Server Active (Emerald)<br/>Phone BLE Paused<br/>[Force Phone BLE Sync] Override<br/>Sensor Settings → desired_device_configs"]
    H -->|"Away"| AWAY["● Connected via Phone BLE (Sky)<br/>[Sync Watch Now] · [Find Watch 0x50/0x72]<br/>Live Measurement [HR · SpO2 · Stress · HRV]<br/>Sensor Settings → Direct BLE Write"]
    AWAY -->|"Tap Live Metric"| LIVE["Live Measurement Bottom Sheet (0x69)<br/>Real-time tnum Readout<br/>Exit/Background → Guaranteed 0x6A Stop"]
```

- **Strict Layer Split:** `ble/protocol/` has zero `android.*` imports so every frame, CRC-16, and parser runs in fast JVM unit tests.
- **Hardware Safety:** Serialized `Mutex` + `CompletableDeferred` GATT queue, `20s` connect timeout + 1 retry (`D-012`), and guaranteed `0x6A` stop on sheet dismiss, back navigation, or app backgrounding.
- **Zero Contention at Home:** When on Home Wi-Fi (or when Local LAN responds within `1.5s` if location permission is denied), Phone BLE pauses so `sync_server` has uninterrupted watch ownership.

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 5.1](./story-5.1-pure-kotlin-ble-protocol-and-golden-tests.md) | Pure Kotlin BLE Protocol Port & Golden Hex Vector Tests | `[x]` Completed |
| [Story 5.2](./story-5.2-bluetooth-gatt-coroutine-transport.md) | Serialized Android BluetoothGatt Coroutine Transport | `[x]` Completed |
| [Story 5.3](./story-5.3-watch-ble-manager-and-handoff-controller.md) | WatchBleManager & BleHandoffController Integration | `[x]` Completed |
| [Story 5.4](./story-5.4-watch-tab-ui-and-live-measurement-sheet.md) | Watch Tab UI, BLE Pairing, Sensor Settings & Live Measurement Sheet | `[x]` Completed |

## Automated Unit Test Criteria & Mock BLE Harness (CI Regression Gate)

Run via `./gradlew testDebugUnitTest` (100% JVM, zero physical BLE hardware required):
- [x] **Protocol Golden Hex Vectors (`ble/protocol/`):** Pure Kotlin JUnit 5 tests cross-checked against `core/tests/` golden hex vectors verify 16-byte checksums, `0x80` error bit, `0xBC` BigData CRC-16/MODBUS chunking & reassembly, and every command/parser (`0x01`, `0x03`, `0x15`, `0x16`, `0x27`, `0x2A`, `0x2C`, `0x36`, `0x37`, `0x38`, `0x39`, `0x3C`, `0x43`, `0x44`, `0x48`, `0x49`, `0x50`, `0x69`, `0x6A`, `0x72`).
- [x] **Reusable Mock Bluetooth Generator (`FakeWatchSimulator` + `FakeGattTransport`):** A deterministic test simulator generates realistic synthetic `HK13_XXXX` Bluetooth packets (16-byte multi-packet HR/Activity/Stress/HRV responses, `0xBC` chunked BigData Sleep/SpO2 streams, battery/DIS/capabilities, sensor configs, and live `0x69` telemetry) plus configurable fault injection (MTU fragmentation, bad checksum/CRC-16, timeout, mid-sync disconnect, `0x80` error response).
- [x] **Serialized GATT Queue Tests:** Coroutine tests with `StandardTestDispatcher` verify concurrent GATT callers execute strictly sequentially, `20s` connect timeout + 1 retry (`D-012`), and clean cancellation/cleanup on disconnect.
- [x] **Full Mock BLE → Room → Server Push Pipeline:** Using `FakeWatchSimulator`, automated tests verify `WatchBleManager.syncWatch()` ingests synthetic HR, Sleep, Activity, SpO2, Stress, HRV, Battery, and Configs into Room with 0 duplicates on repeated syncs, reconciles drifted `desired_device_configs`, queues `PENDING_PUSH`, and always emits `0x6A` stop when live measurement cancels or errors.
- [x] **Handoff & Watch UI Tests:** Unit & Robolectric Compose tests verify all `BleHandoffController` states (Home Wi-Fi, LAN `1.5s` probe fallback when location permission denied, Away+VPN, Away+Offline, `forceOverride = true`) and all 3 `Watch` tab UI states + `LiveMeasurementBottomSheet` `0x6A` disposal cleanup.

## User Acceptance Criteria (On-Device APK Testing)

Install the Epic 5 APK on your Android 15–17 phone with your physical `HK13_XXXX` watch nearby and verify:
- [ ] **Watch Pairing & Permissions:** On `Watch` tab (unpaired state), tap `Scan for HK13 Watch` → grant Android BLE permissions → confirm `HK13_XXXX` is discovered and pairs cleanly (and confirm BLE permissions were never requested earlier on app launch).
- [ ] **At-Home Handoff (`sync_server` Active):** While connected to your configured Home Wi-Fi, open `Watch` → confirm Emerald `● Home Server Active` badge and paused Phone BLE notice; change a Sensor Setting (e.g., HR interval) and verify it queues to `desired_device_configs` and syncs to `web_dashboard`.
- [ ] **Manual Override at Home:** Tap `Force Phone BLE Sync` while at home → confirm the phone connects directly to `HK13_XXXX` and completes a manual sync on demand.
- [ ] **Away-from-Home BLE Control:** Disconnect from Home Wi-Fi → open `Watch` → confirm Sky `● Connected via Phone BLE` state:
  - Tap `Find Watch` → confirm `HK13_XXXX` physically vibrates.
  - Tap `Sync Watch Now` → confirm battery % and fresh watch telemetry (HR, Sleep, Steps, SpO2, Stress, HRV) sync into the phone.
  - Launch Live Measurement (`HR`, `SpO2`, `Stress`, `HRV`) → confirm real-time readings stream with non-jittering numerals, and verify that dismissing the sheet, pressing Back, or backgrounding the app **immediately turns off** the watch's green/red PPG LED (`0x6A` stop).
- [ ] **Away Telemetry Upload:** Reconnect to Home Wi-Fi / VPN → confirm away-from-home watch telemetry pushes to `web_dashboard` without duplicates and triggers Energy Score calculation.

## Out of Scope
- Fabricated One-Key Measurement SpO2/Fatigue or watch-estimated BP values (`prd.md` Non-Goals).
- On-device Energy Score recomputation (server remains authoritative for `energy_scores_5m`).
