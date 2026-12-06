# Roadmap: Android App — Always-Available Watch Actions (Decouple BLE Controls from Home/Away State)

**Status:** Done (Epic 7 — `AD-014`, [Story 7.2](../../android_app/epics/done/epic-07-ui-polish-watch-controls-battery/story-7.2-always-available-watch-actions-and-seamless-sync.md))  
**Target Area:** `android_app/` (`WatchScreen`, `WatchViewModel`, `BleHandoffController`, `SettingsScreen`)

---

## Problem Statement

Currently, [`WatchScreen.kt`](../../android_app/app/src/main/java/com/watchcompanion/app/ui/watch/WatchScreen.kt) branches on `uiState.isAtHome` (determined by [`BleHandoffController.kt`](../../android_app/app/src/main/java/com/watchcompanion/app/ble/BleHandoffController.kt) via Home Wi-Fi SSID or LAN reachability):

- **At Home (`uiState.isAtHome == true`):** Shows `WatchHomeCard` with only **Force Phone BLE Sync** and server-queued sensor settings, while **hiding** `Find Watch`, `Live Measurements` (HR, SpO2, Stress, HRV), and standard `Sync Watch Now`.
- **Away (`uiState.isAtHome == false`):** Shows `WatchAwayCard` with `Sync Watch Now`, `Find Watch`, and the `LiveMeasurementGrid`.

This makes the purpose of Home Wi-Fi BLE handoff confusing and unnecessarily restricts watch functionality when the user is at home. Whether the user is at home or away, direct watch interactions (syncing the watch, finding/vibrating the watch, taking live measurements) should always work over phone BLE. Home Wi-Fi / VPN detection should only govern **server data sync** (e.g., whether the app can reach `web_dashboard` over LAN or VPN), not whether the user can use their watch.

---

## Proposed Solution

1. **Always Expose Watch Controls Regardless of Home/Away State (and Remove Redundant Sync Buttons):**
   - Remove the artificial hiding of `Find Watch` and `Live Measurements` when `isAtHome == true`.
   - Remove the manual **`Sync Watch Now`** and **`Force Phone BLE Sync`** buttons from `WatchScreen`—syncing is handled by **Today** pull-to-refresh, **Logs** pull-to-refresh, and **foreground-resume auto-sync**.
   - Present one unified Watch screen layout where **Find Watch**, **Live Measurements** (`0x69`/`0x6A`), and **Watch Sensor Settings** are always available whenever a watch is paired (while still showing watch battery/sync status context).

2. **Scope Home Wi-Fi / VPN State Strictly to Server Sync:**
   - Keep Home Wi-Fi / LAN / VPN detection focused on **server reachability & data sync** (`SyncCoordinator` / `ServerEndpointResolver` / `StatusPill`):
     - **Home LAN or VPN reachable:** Server sync is available (push/pull health data, body logs, daily notes, and desired watch configs).
     - **Away & no VPN / offline:** Server sync is unavailable/queued (`Offline` / `Pending`), while **all watch BLE features remain 100% usable**.

3. **Live Measurements Inside Metric Detail Views (`MetricDetailScreen`):**
   - Expose a **"Measure Live"** action directly inside [`MetricDetailScreen.kt`](../../android_app/app/src/main/java/com/watchcompanion/app/ui/detail/MetricDetailScreen.kt) for metrics supported by `LiveMetricType` (`0x69`/`0x6A`), reusing the existing `LiveMeasurementSheet` / BLE live-measurement flow:
     - `MetricType.HEART_RATE` (e.g., tapping **Resting HR** on Today) → **Live Heart Rate** (`LiveMetricType.HR`)
     - `MetricType.SPO2` → **Live SpO2** (`LiveMetricType.SPO2`)
     - `MetricType.STRESS_HRV` → **Live HRV** (`LiveMetricType.HRV`) and **Live Stress** (`LiveMetricType.STRESS`)
   - Show the live measurement action whenever a watch is paired (disabled with a clear prompt if BLE permissions are missing or a BLE sync is currently busy), regardless of Home Wi-Fi / Away state.

4. **Today, Logs & Foreground-Resume Sync Behavior:**
   - **Today & Logs pull-to-refresh (`TodayViewModel.refresh()`, `LogsScreen`, and `WatchBleManager.syncWatch()`):** Both **Today** and **Logs** should follow the exact same default sequence regardless of Home vs. Away:
     1. **Watch BLE sync first:** Connect to the paired watch over phone BLE and pull telemetry into the phone's local Room database (do not skip BLE when `AtHome`).
     2. **Server sync afterwards (if reachable):** Once BLE sync finishes (or if no watch is paired / BLE fails), run server sync (`SyncCoordinator`) whenever the server is reachable (Home LAN or VPN / `AwayOnline`); if offline (`AwayOffline` / `LocalOnly`), keep the data in Room until the server is reachable.
   - **App foreground resume (`MainActivity.kt` `ON_RESUME`):** Ensure returning from background to foreground automatically triggers sync (server sync via `SyncCoordinator` is already wired on `ON_RESUME`; keep this automatic and reliable so manual sync buttons aren't needed in Settings).
   - **Remove redundant Sync button from Settings (`SettingsScreen.kt`):** Remove the **"Sync with Server"** button (`settings_sync_server_btn`) from `ServerSyncSectionCard` in **Settings → Server & Sync** (keeping only server URL / connection configuration and status), since **Today** pull-to-refresh, **Logs** pull-to-refresh, and **foreground-resume auto-sync** already cover syncing.

5. **Clarify or Simplify Handoff UI Copy:**
   - Update Watch & Settings copy so users clearly understand that Home Wi-Fi / Server settings control **server synchronization**, and never block local phone-to-watch BLE actions.

---

## Acceptance Criteria

- [ ] `Find Watch`, `Live Measurements`, and `Watch Sensor Settings` are visible and functional on `WatchScreen` whether the user is on Home Wi-Fi, VPN, or Away/Offline.
- [ ] `Sync Watch Now` and `Force Phone BLE Sync` buttons are removed from `WatchScreen` (and `Sync with Server` is removed from **Settings → Server & Sync**).
- [ ] `MetricDetailScreen` provides a **"Measure Live"** action for Heart Rate, SpO2, and Stress/HRV (launching `LiveMeasurementSheet` directly from the metric view).
- [ ] Pull-to-refresh on both **Today** and **Logs** always runs **Watch BLE sync first**, followed by **Server sync** if the server is reachable (Home LAN or VPN), regardless of Home vs. Away state.
- [ ] Returning the app from background to foreground automatically triggers sync (`ON_RESUME`).
- [ ] **Settings → Server & Sync** no longer shows a manual **"Sync with Server"** button (`settings_sync_server_btn`).
- [ ] Being away from home without VPN only disables/defers **server sync**, never local watch BLE actions.
- [ ] `WatchScreen` no longer hides watch capabilities behind an `At Home` vs `Away` mode split.
- [ ] Existing Watch & MetricDetail UI tests, ViewModel unit tests, and `ktlint` pass.
