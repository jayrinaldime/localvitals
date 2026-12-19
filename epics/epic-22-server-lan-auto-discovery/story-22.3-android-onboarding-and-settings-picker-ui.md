# Story 22.3: Android 1-Tap **"Local Servers Found"** Picker UI

**Status:** `[x]` Completed  
**Scope:** `android_app/`

## Goal
Surface auto-discovered LocalVitals servers as a compact, 1-tap **"Local Servers Found"** section above the **Local LAN URL** input in both **Onboarding (`ServerSetupScreen`)** and **Settings (`ServerConfigSheet`)**, respecting Android 17+ `ACCESS_LOCAL_NETWORK` runtime permission (`AD-010`) and keeping manual URL entry intact.

## Implementation Tasks
1. **String Resources (`android_app/app/src/main/res/values/strings.xml`):**
   - Add localized labels for section header (`Local servers found`), searching status (`Searching your Wi-Fi…`), empty state (`No servers found on this Wi-Fi. You can enter the URL manually below.`), auth badge (`Token required`), rescan button (`Scan again`), and permission hint.
2. **Reusable Composable (`DiscoveredServersSection.kt`):**
   - Renders above the **Local LAN URL** field in both `ServerSetupScreen` and `ServerConfigSheet`:
     - Header row with `"Local servers found"` + subtle searching spinner / `"Scan again"` button.
     - List of clickable server cards/rows displaying `server.name`, `http://<host>:<port>`, and optional `"Token required"` chip when `authRequired == true`.
     - Subtle empty state after a short timeout if nothing is found (never blocking manual URL input).
   - Lifecycle management: `DisposableEffect` + `LifecycleEventEffect(ON_START)` / `ON_STOP` to call `discovery.start()` when visible and `discovery.stop()` immediately when leaving or backgrounding.
3. **Android 17+ Permission Handling (`AD-010`):**
   - Reuse the existing `ACCESS_LOCAL_NETWORK` runtime permission check (`Build.VERSION.SDK_INT >= 37`).
   - If already granted (or API `< 37`), start discovery automatically on screen display.
   - If not granted on API 37+, show a compact `"Grant local network access to scan"` button rather than silently spamming failed sockets.
4. **Onboarding &amp; Settings Wiring:**
   - **`ServerSetupScreen` (`OnboardingScreens.kt`):** Tapping a discovered server sets `localUrl = server.baseUrl` and immediately triggers `onTestConnection` (unless `authRequired == true` and the token field is empty, in which case focus/highlight the Bearer Token field with a helpful prompt).
   - **`ServerConfigSheet` (`SettingsScreen.kt`):** Same 1-tap fill + verify behavior while preserving the existing `Remote / VPN URL` and `Bearer Token` fields untouched.

## Automated Unit Test Criteria
- ViewModel / state helper tests verify selecting a discovered server fills `localUrl` correctly, triggers connection verification when no token is required, and prompts for token when `authRequired == true` with an empty token.
- Compose/Robolectric or unit checks verify empty/searching/found states and lifecycle `start()` / `stop()` invocations via `FakeLanServerDiscovery`.
- Verification commands: `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Evidence &amp; Artifacts
- *(To be populated during implementation in `epics/epic-22-server-lan-auto-discovery/artifacts/`.)*
