# Story 27.1: Pure-Kotlin `ZeppHelioDriver` &amp; Android Keystore `authKey` Storage

**Status:** `[x]` Completed  
**Scope:** `android_app/`

## Goal
Mirror the `core/` wearable driver abstraction in pure Kotlin (`ble/protocol/zepp/` with zero `android.*` imports) so `android_app/` supports both `HK13_XXXX` and Amazfit Helio Strap over native `BluetoothGatt` without regressing `HK13_XXXX`.

## Implementation Tasks
1. **Pure-Kotlin Zepp Protocol Layer (`ble/protocol/zepp/`):**
   - `B163Ecdh.kt`: Pure-Kotlin NIST B-163 ECDH (`GF(2^163)` using `BigInteger` / bit operations) matching `core/ble/zepp/crypto_b163.py`.
   - `ChannelV2Framer.kt` &amp; `O4gCipher.kt`: Channel V2 (`0016`/`0017`) MTU chunking, ACK (`0x04`), unsolicited packet filtering, and `AES/ECB/NoPadding` + CRC32 + nonce encryption.
   - `GdspCodecs.kt` &amp; `ZeppControlCodecs.kt`: Binary decoders for all verified GDSP streams + Mod `10`/`15`/`22`/`23`/`24`/`73` payloads.
2. **Driver Split &amp; Keystore Secret Storage:**
   - Extend `SecureTokenStore` (Android Keystore AES-256-GCM) with per-MAC `saveDeviceAuthKey(mac, keyBytes)` / `getDeviceAuthKey(mac)` / `deleteDeviceAuthKey(mac)`.
   - Refactor `WatchBleManager` to dispatch by `device.driverId` between `Hk13BleDriver` (existing logic untouched) and `ZeppHelioBleDriver`.
3. **Mock Simulator (`app/src/test/`):**
   - Add `FakeHelioStrapSimulator` + golden hex parity tests against Story 23.3 fixtures.

## Automated Unit Test &amp; Lint Criteria
- Pure-Kotlin JVM unit tests for `B163Ecdh`, `O4gCipher`, `ChannelV2Framer`, `GdspCodecs`, and `FakeHelioStrapSimulator` end-to-end sync.
- Existing `FakeWatchSimulator` (`HK13_XXXX`) tests remain 100% green.
- `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Evidence &amp; Artifacts
- [`artifacts/story-27.1-zepp-protocol-verification.md`](./artifacts/story-27.1-zepp-protocol-verification.md)
