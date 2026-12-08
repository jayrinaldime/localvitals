# Epic 18: Direct Mobile Open Food Facts Barcode Lookup (Per-Profile Setting)

**Status:** `Completed`

## Goal
Enable fast, reliable packaged-food barcode scanning directly from the Android app even when away from home without VPN (or in standalone local-only mode), while preserving per-profile privacy control and home-server cache priority:
1. **Per-Profile Opt-In Setting (Enabled by Default):** Add a per-profile `open_food_facts_enabled` toggle (default `true`) in Settings so any profile can opt out of external Open Food Facts lookups and rely strictly on the local Food Library and on-device Label OCR.
2. **Priority-Ordered Parallel Resolution (`1 > 2 > 3`):**
   - **Tier 1 — Local Room `food_items`:** Checked first (`< 5 ms`) for instant offline hits with zero network leakage.
   - **LAN / VPN Gate for Tier 2:** Only launch **Tier 2 (Home Server `GET /api/v1/diet/barcode/{code}`)** when on the local network (LAN) or VPN. When away without VPN or in local-only mode, skip Tier 2 completely and run **Tier 3 (Direct Mobile Open Food Facts)** immediately with zero server-probe delay.
   - **Parallel `2 > 3` Arbitration (when on LAN or VPN):** Run Tier 2 and Tier 3 concurrently inside `coroutineScope` with strict **`2 > 3`** priority—cancelling Tier 3 immediately on a Tier 2 hit (`SyncState.SYNCED`), or returning Tier 3 (`SyncState.PENDING_PUSH` so it syncs back to the server later) whenever Tier 2 misses, fails, or returns `503`.
3. **Clear Scanner UX:** Surface accurate per-profile opt-out messaging in `BarcodeMissCard` with 1-tap handoff to **Scan Label (OCR)**.

## Storyboard — Priority-Ordered Barcode Lookup (`1 > 2 > 3`)

```mermaid
flowchart TD
    SCAN["Barcode Scanned / Typed"] --> T1{"Tier 1: Local Room<br/>food_items?"}
    T1 -->|"Hit (< 5 ms)"| CONFIRM["Confirm & Log<br/>(Zero Network)"]
    T1 -->|"Miss"| OPT{"Profile Setting:<br/>Open Food Facts Enabled?"}
    OPT -->|"Opted Out (false)"| DISABLED["OffDisabled Card<br/>-> Scan Label (OCR)"]
    OPT -->|"Enabled (default true)"| NET{"On Local LAN<br/>or VPN?"}
    NET -->|"No (Mobile Data / Local-Only)"| T3ONLY["Tier 3 Only:<br/>Direct Mobile OFF API"]
    NET -->|"Yes (LAN or VPN)"| PAR["Run in Parallel:<br/>Tier 2 (Home Server) + Tier 3 (Direct OFF)"]
    PAR -->|"Tier 2 Hit"| WIN2["Cancel Tier 3 -> Cache SYNCED<br/>Confirm & Log"]
    PAR -->|"Tier 2 Miss / 503 / Error + Tier 3 Hit"| WIN3["Cache PENDING_PUSH<br/>Confirm & Log"]
    T3ONLY -->|"Hit"| WIN3
    T3ONLY -->|"404 / status=0"| NOTFOUND["NotFound Card<br/>-> Scan Label (OCR)"]
    PAR -->|"Both Miss"| NOTFOUND
```

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 18.1](./story-18.1-per-profile-off-preference-and-direct-client.md) | Per-Profile Open Food Facts Preference & Direct Open Food Facts HTTP Client | `[x]` Completed |
| [Story 18.2](./story-18.2-parallel-priority-barcode-lookup-and-lan-vpn-gate.md) | Priority-Ordered Parallel Barcode Lookup (`1 > 2 > 3`) & LAN/VPN Gate | `[x]` Completed |
| [Story 18.3](./story-18.3-settings-toggle-scanner-ux-and-verification.md) | Per-Profile Settings Toggle, Scanner Feedback & Verification Gate | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)

Run via `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`:
- [x] **Per-Profile Preference:** `PreferencesRepositoryTest` verifies `openFoodFactsEnabled` defaults to `true` per profile, persists independently across multiple profile IDs, and migrates cleanly when remapping `OFFLINE_USER_ID (-1L)` to a server profile ID.
- [x] **Direct OFF Client:** `OpenFoodFactsClientTest` (`MockWebServer`) verifies `GET /api/v2/product/{code}.json`, `User-Agent` header, full `nutriments` parsing (`kcal`, `protein`, `carbs`, `fat`, `fiber`, `sugar`, `sodium`/`salt`), `404` / `status: 0` → `NotFound`, and `IOException` handling.
- [x] **Parallel `1 > 2 > 3` & LAN/VPN Gate:** `BarcodeAndScannerFlowTest` verifies:
  1. Tier 1 local hit makes 0 network calls.
  2. Profile opted out (`false`) returns `OffDisabled` with 0 network calls.
  3. Away / local-only (not on LAN or VPN) skips Tier 2 and hits Tier 3 directly, caching as `PENDING_PUSH`.
  4. On LAN or VPN, Tier 2 and Tier 3 run in parallel and **Tier 2 always wins** when both return a hit (even if Tier 3 finishes first).
  5. On LAN or VPN, when Tier 2 returns `503` or `404` and Tier 3 hits, Tier 3 is returned and cached as `PENDING_PUSH`.
- [x] **Settings & Scanner UI:** `SettingsViewModelTest` and Compose tests verify toggling Open Food Facts updates only the active profile and `BarcodeMissCard` displays the updated opt-out message.

## User Acceptance Criteria (On-Device APK Testing)

Install the Epic 18 APK on your Android 15–17 phone and verify:
- [ ] **Away from Home (Cellular, No VPN):** Scanning a packaged barcode not yet in your Food Library resolves via Open Food Facts directly on mobile, logs the item, and syncs it to your home server once back on LAN/VPN.
- [ ] **At Home (LAN or VPN):** Scanning an unknown barcode prefers your home server response when available, and still falls back to mobile Open Food Facts if `WATCH_OFF_API_URL` is disabled on the server.
- [ ] **Per-Profile Opt-Out:** Turning off **Open Food Facts Barcode Lookup** in Settings for Profile A stops external lookups for Profile A (showing the opt-out message + **Scan Label (OCR)** button), while switching to Profile B still has it enabled by default.

## Out of Scope
- Changing the backend `GET /api/v1/diet/barcode/{code}` contract or forcing server-side `WATCH_OFF_API_URL` to be enabled.
- Syncing the `open_food_facts_enabled` toggle to `web_dashboard` (can be added later as a column on `users` if desired).
