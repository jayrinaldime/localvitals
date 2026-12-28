# Story 28.2: Android Pairing `authKey` Prompt, Keystore Save &amp; Live ECDH Verification

**Status:** `[ ]` Todo  
**Scope:** `android_app/` (`BlePairingSheet.kt`, `WatchViewModel.kt`, `WatchSectionCallbacks.kt`, `WatchBleManager.kt`, `res/values/strings.xml`)

## Goal
Update the Android watch pairing flow so selecting an **Amazfit Helio Strap** (`driverId == "zepp_helio_strap"`) prompts the user for the 16-byte hex `authKey`, validates it via `HelioConfigHelpers.parseAuthKeyHex`, verifies live Phase 2 NIST B-163 ECDH authentication against the strap, and persists the key in `SecureTokenStore` (Android Keystore AES-256-GCM)—while leaving `HK13_XXXX` 1-tap pairing untouched.

## Implementation Tasks
1. **Pairing Sheet 2-Step Helio Flow (`BlePairingSheet.kt`):**
   - Show a subtle model badge (`Helio Strap` vs `HK13`) on scanned rows when `driverId == "zepp_helio_strap"`.
   - When the user taps a `zepp_helio_strap` device, transition the sheet to an **Auth Key step** (masked/toggleable 32-hex-char input accepting optional `0x` prefix, spaces, or dashes, with inline validation error and "Verify &amp; Pair" + "Back" buttons).
   - Display a loading spinner during live ECDH verification and surface actionable errors (invalid key, wrong key / auth rejected, or strap out of range / connected to another phone).
2. **ViewModel &amp; Manager Verification (`WatchViewModel.kt`, `WatchBleManager.kt`):**
   - Add `pairHelioWatch(watch: ScannedWatch, authKeyHex: String)` that:
     1. Parses the 16-byte key via `HelioConfigHelpers.parseAuthKeyHex`.
     2. Connects via `transportFactory.create()` + `ZeppHelioClient.authenticate(authKey)` to prove the key works on live hardware.
     3. Saves the key to `SecureTokenStore.saveDeviceAuthKey(mac, keyBytes)` and upserts `DeviceEntity(driverId = "zepp_helio_strap")` + `DeviceAssignmentEntity`.
   - Keep `pairScannedWatch(watch)` for `qcwireless_hk13` unchanged (1-tap pair).
3. **Update / Set Auth Key on Existing Paired Helio Strap (`WatchSectionCallbacks.kt`):**
   - If a paired Helio Strap (e.g., pulled from server profile sync) is missing a local `authKey` in `SecureTokenStore`, show an inline **"Auth Key Required — Set Key"** banner &amp; sheet on `WatchPairedCard`, plus an **"Update Auth Key"** action.

## Automated Unit Test &amp; Lint Criteria
- Unit tests in `WatchViewModelTest` / `WatchBleManagerTest` covering:
  - Tapping `zepp_helio_strap` opens auth-key step (does NOT pair immediately).
  - Invalid hex is rejected before BLE connect; valid hex runs `ZeppHelioClient.authenticate` via `FakeHelioStrapSimulator`, saves to `SecureTokenStore`, and pairs.
  - Failed ECDH auth shows error and does NOT persist device or key.
  - Tapping `qcwireless_hk13` still pairs immediately in 1 tap.
- `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-28-helio-strap-android-wiring-and-decoder-fixes/artifacts/`.)*
