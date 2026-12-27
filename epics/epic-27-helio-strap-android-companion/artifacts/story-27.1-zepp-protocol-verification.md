# Story 27.1 Verification Evidence

- Date: 2026-12-28
- Component: `android_app/`
- Pure-Kotlin protocol package created (`zero android.* imports`):
  - `ble/protocol/zepp/ZeppConstants.kt`
  - `ble/protocol/zepp/B163Ecdh.kt` (NIST B-163 `sect163r2` ECDH over `GF(2^163)`)
  - `ble/protocol/zepp/O4gCipher.kt` (`AES/ECB/NoPadding` + nonce + CRC32 + AuthModule2 challenge builder)
  - `ble/protocol/zepp/ChannelV2Framer.kt` (MTU chunking, ACK frame builder/parser, reassembler)
  - `ble/protocol/zepp/GdspCodecs.kt` (GDSP stream decoders + `0x2A2B` + `0x2A19` + `00000006` + BLE HRS `0x2A37`)
  - `ble/protocol/zepp/ZeppControlCodecs.kt` (Mod 10/15/22/23/24/73 builders & parsers)
  - `ble/zepp/ZeppHelioClient.kt` (coroutine-based Channel V2 / AuthModule2 / GDSP Mod 75 client)
- Per-MAC Android Keystore AES-256-GCM device authKey storage added to `data/prefs/SecureTokenStore.kt`:
  - `saveDeviceAuthKey(mac, keyBytes)` / `getDeviceAuthKey(mac)` / `hasDeviceAuthKey(mac)` / `deleteDeviceAuthKey(mac)`
- Test simulator & golden hex parity suite:
  - `app/src/test/java/com/watchcompanion/app/ble/zepp/FakeHelioStrapSimulator.kt`
  - `app/src/test/java/com/watchcompanion/app/ble/zepp/ZeppProtocolTest.kt`
- Result: `./gradlew testDebugUnitTest --tests "com.watchcompanion.app.ble.zepp.ZeppProtocolTest"` -> `BUILD SUCCESSFUL` (all golden hex vectors matching `core/tests/fixtures/zepp/` + end-to-end auth, GDSP pull, vibrate, settings, and alarms).
