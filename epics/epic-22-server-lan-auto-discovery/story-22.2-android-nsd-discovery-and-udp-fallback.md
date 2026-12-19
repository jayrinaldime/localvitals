# Story 22.2: Android `NsdManager` &amp; UDP Fallback Discovery Client

**Status:** `[x]` Completed  
**Scope:** `android_app/`

## Goal
Implement a zero-new-dependency LAN server discovery layer in `android_app/` using Android's native **`NsdManager`** (`discoverServices` + modern API 34+ `registerServiceInfoCallback`) paired with an optional **UDP broadcast fallback (`8766`)**, exposing a clean deduplicated `StateFlow<List<DiscoveredServer>>` that stops cleanly when leaving the screen.

## Implementation Tasks
1. **Pure-Kotlin Models &amp; Parser (`android_app/app/src/main/java/com/watchcompanion/app/data/remote/discovery/LanDiscoveryModels.kt`):**
   - `data class DiscoveredServer(val name: String, val host: String, val port: Int, val apiPath: String = "/api/v1", val authRequired: Boolean = false, val source: DiscoverySource)` (`enum class DiscoverySource { MDNS, UDP }`).
   - Computed `baseUrl`: `"http://$host:$port"`.
   - `parseUdpDiscoveryResponse(jsonBytes: ByteArray, senderIp: String): DiscoveredServer?` (using existing `kotlinx-serialization-json`; rejects invalid ports `<= 0` or `> 65535` and malformed JSON).
   - `mergeDiscoveredServers(existing: List<DiscoveredServer>, incoming: DiscoveredServer): List<DiscoveredServer>` deduplicating by `(host, port)` and preferring `MDNS` metadata over `UDP` when both find the same server.
2. **Discovery Interface (`LanServerDiscovery.kt`):**
   - `interface LanServerDiscovery`:
     - `val servers: StateFlow<List<DiscoveredServer>>`
     - `val isSearching: StateFlow<Boolean>`
     - `fun start()`
     - `fun stop()`
   - Add `FakeLanServerDiscovery` in `app/src/test/` for deterministic ViewModel/UI unit tests.
3. **Android `NsdManager` + UDP Implementation (`AndroidLanServerDiscovery.kt`):**
   - Browse `_localvitals._tcp.` via `NsdManager.discoverServices(...)` + `registerServiceInfoCallback(serviceInfo, executor, callback)` (non-deprecated API 34+ path; `minSdk = 35`).
   - Extract IPv4 address from `serviceInfo.hostAddresses` (preferring IPv4, falling back to first non-link-local address), `port`, and TXT attributes (`server_name`, `api_path`, `auth_required`).
   - Track active `ServiceInfoCallback` instances so `stop()` unregisters every callback and stops discovery cleanly (zero leaks).
   - Optionally fire a short UDP broadcast probe (`LOCALVITALS_DISCOVER` to `255.255.255.255:8766`, listening up to `1.5s` on a coroutine `Dispatchers.IO` job) when `start()` is invoked, cancelling the job cleanly in `stop()`.
   - Catch `SecurityException` (e.g., if `ACCESS_LOCAL_NETWORK` is not yet granted on Android 17+) and `IOException` safely so discovery fails softly without crashing.
4. **DI Wiring (`AppContainer.kt`):**
   - Expose `lanServerDiscovery: LanServerDiscovery` on `AppContainer` (`DefaultAppContainer` constructs `AndroidLanServerDiscovery(context, dispatchers)`).

## Automated Unit Test Criteria
- `parseUdpDiscoveryResponse` parses valid payloads, falls back to `senderIp`, and rejects malformed/out-of-range port payloads.
- `mergeDiscoveredServers` deduplicates by `(host, port)` and keeps `MDNS` metadata ahead of `UDP`.
- `DiscoveredServer.baseUrl` formats `http://<host>:<port>` cleanly.
- `start()` / `stop()` lifecycle is idempotent and clears/stops cleanly without leaking callbacks.
- Verification commands: `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Evidence &amp; Artifacts
- *(To be populated during implementation in `epics/epic-22-server-lan-auto-discovery/artifacts/`.)*
