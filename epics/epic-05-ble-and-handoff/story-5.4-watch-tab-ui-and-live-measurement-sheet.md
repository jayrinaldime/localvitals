# Story 5.4: Watch Tab UI, BLE Pairing, Sensor Settings & Live Measurement Sheet

**Epic:** [Epic 5 — Direct Android BLE (`HK13_XXXX`) & Home Wi-Fi Handoff](./README.md)  
**Status:** `Completed`

## Scope
Build the `Watch` tab UI (`ui_design.md` Sections 4.2 & 5.4) covering the No-Watch Empty State & BLE Scan/Pair flow, At-Home paused state (with Force Phone BLE Sync override), Away active state (Sync Watch Now, Find Watch), Live Measurement modal bottom sheet (`HR` / `SpO2` / `Stress` / `HRV`), and Watch Sensor Settings panel.

## Tasks
- [x] Build `WatchViewModel` & `WatchScreen` handling all 3 primary states:
  1. **No Watch Paired (`ui_design.md` 4.2):** Calm empty state with `Scan for HK13 Watch` CTA requesting `BLUETOOTH_SCAN` & `BLUETOOTH_CONNECT` runtime permissions (API 35+), scanning sheet listing discovered watches (`HK13_XXXX`, signal strength), and pairing/saving to Room (`DeviceEntity` + `DeviceAssignmentEntity` with `syncState = "PENDING_PUSH"`, triggering `SyncCoordinator.triggerForegroundSync()` when online so `POST /api/v1/users/{id}/devices` registers the assignment on the server). Also wire the optional "Pair Watch Now" button in `LocalProfileSetupScreen` (`Story 3.3`) to this scanning/pairing sheet.
  2. **At Home — `sync_server` Active (`ui_design.md` 5.4A):** Watch name + battery %, Emerald `● Home Server Active` pill, last sync time, explanation that Phone BLE is paused on Home Wi-Fi, outlined `Force Phone BLE Sync` override button, and Sensor Settings card writing to `desired_device_configs` (with `Synced` / `Pending` / `Drift` badges).
  3. **Away — Phone BLE Active (`ui_design.md` 5.4B):** Watch name + battery %, Sky `● Connected via Phone BLE` pill, last phone sync time, primary `Sync Watch Now` CTA, `Find Watch` button (`0x50`/`0x72`), Live Measurement 2×2 action grid (`♥ HR`, `◉ SpO2`, `⚡ Stress`, `∿ HRV`), and Sensor Settings card (direct BLE write + Room persistence).
- [x] Build `LiveMeasurementBottomSheet`:
  - Displays real-time tabular numeral (`tnum`) metric readout, animated pulse/status indicator, elapsed timer, and `Stop` CTA.
  - Uses `DisposableEffect` + `LifecycleEventEffect(ON_STOP)` to guarantee `0x6A` stop is sent on back press, sheet dismiss, or app backgrounding (`ui_design.md` Section 7 Rule 4).
- [x] Add `WatchViewModel` unit tests and Robolectric Compose UI tests covering Empty State, At-Home paused state, Away active state, and Live Measurement sheet cleanup.

## Acceptance Criteria
- Runtime BLE permissions are requested only when scanning/connecting (never on app launch for watchless users).
- Dismissing or backgrounding the Live Measurement sheet always invokes `WatchBleManager` stop (`0x6A`).
- All unit, Compose UI, and `lintDebug` permission checks pass.

## Evidence & Artifacts
- JUnit XML report (`WatchViewModelTest`, 3/3 passed): [`story-5.4-watch-viewmodel-tests.xml`](./artifacts/story-5.4-watch-viewmodel-tests.xml)
- JUnit XML report (`WatchScreenUiTest`, 5/5 passed): [`story-5.4-watch-ui-tests.xml`](./artifacts/story-5.4-watch-ui-tests.xml)
- Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`, 94/94 total tests passed): [`story-5.4-gradle-verification-gate.txt`](./artifacts/story-5.4-gradle-verification-gate.txt)
