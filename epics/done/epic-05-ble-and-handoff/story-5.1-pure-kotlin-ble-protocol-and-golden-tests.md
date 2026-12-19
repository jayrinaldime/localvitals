# Story 5.1: Pure Kotlin BLE Protocol Port & Golden Hex Vector Tests

**Epic:** [Epic 5 — Direct Android BLE (`HK13_XXXX`) & Home Wi-Fi Handoff](./README.md)  
**Status:** `Completed`

## Scope
Port the verified `HK13_XXXX` BLE protocol (`docs/bluetooth_spec.md` & `core/src/core/protocol/`) into pure Kotlin under `ble/protocol/` with **zero `android.*` imports**, covering 16-byte fixed frames, `0xBC` BigData CRC-16/MODBUS framing/reassembly, all verified command builders & response parsers, and JUnit 5 golden hex vector tests matching `core/tests/`.

## Tasks
- [x] Define GATT UUID constants (`6e40fff0` primary service, `6e400002` write, `6e400003` notify; `de5bf728` BigData service, `de5bf729` notify, `de5bf72a` write; `0x180A` DIS `0x2A26`/`0x2A27`/`0x2A28`; `0x2902` CCCD).
- [x] Implement 16-byte fixed packet framing (`Packet16.kt`):
  - `buildFrame(cmd, payload)` computing checksum `sum(bytes[0..14]) & 0xFF`.
  - `parseFrame(bytes)` validating length, checksum, and error flag (`cmd & 0x80`).
- [x] Implement `0xBC` BigData framing & chunk reassembly (`BigDataFrame.kt`):
  - CRC-16/MODBUS computation & validation (`0xFFFF` for empty payload).
  - Multi-packet MTU chunker (min 20 bytes) and stateful `BigDataReassembler` for incoming notifications.
- [x] Implement command builders & response parsers for all MVP v1 verified commands:
  - Clock sync (`0x01`), Battery & charging state (`0x03`), Device capabilities bitmask (`0x3C`).
  - 5-min Heart Rate history (`0x15`, 288 samples/day multi-packet).
  - Sleep & Naps: New BigData protocol (`0x27`) and legacy 15-min epochs (`0x44`).
  - 15-min Activity (`0x43`) & Daily Totals (`0x48`).
  - Hourly SpO2 (`0x2A` BigData) & Manual SpO2 (`0x49` BigData).
  - 30-min Stress history (`0x37`) & 30-min HRV history (`0x39`).
  - Sensor configs read/write: HR interval (`0x16`), Auto SpO2 (`0x2C`), Stress switch (`0x36`), HRV switch (`0x38`).
  - Watch controls: Find Device / Vibrate (`0x50`, `0x72`).
  - Live measurements (`0x69` start / `0x6A` stop for `type=1` HR, `type=3` SpO2, `type=8` Stress, `type=10` HRV) + unsolicited push notifications (`0x73`/`0x78`).
- [x] Write JUnit 5 tests in `src/test/` using golden hex vectors cross-checked against `core/tests/` and edge cases (bad checksum, `0x80` error flag, truncated BigData packets, bad CRC-16, midnight-crossing sleep).

## Acceptance Criteria
- `ble/protocol/` has zero `android.*` imports.
- Every golden hex vector test passes on the host JVM in `< 5s`.

## Evidence & Artifacts
- JUnit XML report (`BleProtocolGoldenTest`, 9/9 passed): [`story-5.1-protocol-golden-tests.xml`](./artifacts/story-5.1-protocol-golden-tests.xml)
- Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`): [`story-5.4-gradle-verification-gate.txt`](./artifacts/story-5.4-gradle-verification-gate.txt)
