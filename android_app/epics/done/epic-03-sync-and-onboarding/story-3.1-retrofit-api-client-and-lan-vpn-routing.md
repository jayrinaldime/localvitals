# Story 3.1: Retrofit API Client, Bearer Auth & LAN/VPN Routing

**Epic:** [Epic 3 — Bidirectional Server Sync, Onboarding & Settings](./README.md)  
**Status:** `Completed`

## Scope
Build the Retrofit + OkHttp + `kotlinx-serialization-json` client matching `web_dashboard`'s REST & mobile sync contracts, with encrypted Bearer token injection (redacted in logs), dynamic Local LAN → Remote/VPN endpoint selection, and `MockWebServer` contract tests.

## Tasks
- [x] Define `@Serializable` DTOs under `data/remote/dto/` matching `core/src/core/sync/mobile.py` and `web_dashboard/backend/src/web_dashboard/routers/`:
  - `VersionResponse` (`GET /api/v1/version`)
  - `UserProfileDto` (`GET /api/v1/users`, including `primary_watch_name`, `last_sync_utc`, `avatar_updated_utc`) + `UserCreateRequest` / `UserUpdateRequest`
  - `MobileSyncPushRequest` & `MobileSyncPushResponse` (`POST /api/v1/sync/mobile/push?user=<slug>`, including `device_configs` in `telemetry` and `config_key` on `desired_device_configs`)
  - `MobileSyncPullResponse` (`GET /api/v1/sync/mobile/pull?user=<slug>`, including `server_utc`, `sync_version`, `has_more`, `next_cursor`, `profile` with `avatar_updated_utc` and `assigned_watches[].last_sync_utc`, `daily_notes`, `body_weight_logs`, `body_height_logs`, `desired_device_configs`, `device_configs`, daily rollups, `energy_scores_5m`, and intraday telemetry).
  - `AssignDeviceRequest` (`POST /api/v1/users/{user_id}/devices`) so watches paired offline on Android register their `DeviceAssignment` on the server before pushing `desired_device_configs` or pulling `assigned_watches`.
- [x] Create `WatchApiService` Retrofit interface (`version`, `getUsers`, `createUser`, `updateUser`, `assignDevice`, `getUserAvatar`, `uploadUserAvatar`, `deleteUserAvatar`, `mobilePush`, `mobilePull`) with dynamic base-URL routing (OkHttp host/scheme/port-rewriting interceptor or cached per-URL service instances) so switching between Local LAN HTTP and Remote/VPN HTTPS works seamlessly at runtime without rebuilding singletons.
- [x] Implement `AuthInterceptor` reading the token from `SecureTokenStore` and attaching `Authorization: Bearer <token>` when non-empty; configure `HttpLoggingInterceptor` to strictly redact `Authorization` headers.
- [x] Implement `ServerEndpointResolver`:
  - Probe Local LAN URL (`GET /api/v1/version`, `1.5s` connect/read timeout) first.
  - Fall back to optional Remote/VPN URL if LAN is unreachable.
  - Return structured `ReachabilityResult` (`LocalLan`, `RemoteVpn`, `Unreachable`, `AuthFailed`).
- [x] Implement `BleHandoffController` (`ble/BleHandoffController.kt` — pure connectivity + `ServerEndpointResolver` probe, zero GATT dependency) so `StatusPill` and `SettingsScreen` (`Story 3.4`) report live `AtHome` / `AwayOnline` / `AwayOffline` status immediately in Epic 3 and `WatchBleManager` consumes it directly in Epic 5:
  - Read Wi-Fi SSID via API 35+ `ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO)` (`WifiInfo.ssid`, stripping surrounding double quotes — never deprecated `WifiManager.connectionInfo`).
  - Connected to configured Home Wi-Fi SSID **or** Local LAN `/api/v1/version` responds within `1.5s` → `AtHome` (Phone BLE Paused; Server Sync via LAN).
  - Away + Remote/VPN URL responds → `AwayOnline` (Phone BLE Active; Server Sync via VPN).
  - Away + No server responds → `AwayOffline` (Phone BLE Active; Queue locally in Room).
  - Gracefully fall back to the `1.5s` LAN probe if `ACCESS_FINE_LOCATION` / OS Location toggle is off or Android returns `"<unknown ssid>"`.
- [x] Write OkHttp `MockWebServer` tests covering:
  - JSON serialization/deserialization of push & pull payloads.
  - Bearer header injection and `401 Unauthorized` handling.
  - Automatic LAN → VPN fallback when LAN times out or fails.
  - HTTP `500` error propagation without corrupting local state.

## Acceptance Criteria
- All `MockWebServer` contract tests pass on JVM without requiring a live server.
- No `Authorization` token is ever emitted in logcat or debug HTTP logs.

## Evidence & Artifacts
- [`story-3.1-api-client-tests.xml`](./artifacts/story-3.1-api-client-tests.xml) — `WatchApiClientAndResolverTest` (4/4 passing: push/pull JSON contract, Bearer auth + log redaction, LAN → VPN fallback, HTTP 401/500).
- [`story-3.1-handoff-tests.xml`](./artifacts/story-3.1-handoff-tests.xml) — `BleHandoffControllerTest` (4/4 passing: SSID sanitization, LAN probe fallback, AwayOnline VPN, LocalOnly).
- [`story-3.4-gradle-verification-gate.txt`](./artifacts/story-3.4-gradle-verification-gate.txt) — Full verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`).
