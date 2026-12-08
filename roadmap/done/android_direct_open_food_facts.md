# Android: Direct Mobile Open Food Facts Barcode Lookup (Per-Profile Setting)

> **Status:** Planned  
> **Target Surface:** `android_app` (`BarcodeLookupRepository.kt`, `OpenFoodFactsClient.kt`, `SettingsScreen.kt`, `SettingsViewModel.kt`, `DietScannerScreen.kt`, `strings.xml`) and optionally `core` / `web_dashboard` if synced on `users`

---

## Problem

Currently, `BarcodeLookupRepository` checks the local Room `food_items` cache and then falls back only to the home server proxy (`GET /api/v1/diet/barcode/{code}`). If the user is out shopping with normal mobile internet—without VPN/Tailscale connected to their home server, with `WATCH_OFF_API_URL` unset on the server, or in standalone local-only mode—scanning an unknown barcode fails with an offline miss even though the phone is online.

---

## Planned Solution

Allow the Android app to query the public Open Food Facts v2 API directly from the phone when needed, controlled by a **per-profile** setting that is **enabled (opt-in) by default** so users can opt out per profile for strict zero-third-party-traffic privacy:

1. **Per-Profile Opt-In Setting (Default `true`, Opt-Out Supported):**
   - Scope `open_food_facts_enabled` **per user profile** (default `true`).
   - Switching profiles in Settings automatically switches the active toggle state; linking an offline profile (`OFFLINE_USER_ID = -1L`) to a server profile preserves its preference.
   - Surface a toggle in **Settings** (scoped to the active profile) explaining that unknown barcodes are looked up via Open Food Facts and cached locally, and can be turned off at any time to rely solely on the local Food Library and on-device Label OCR.
   - *(Implementation choice at epic start: store per-profile in Room/`UserProfileEntity` + optional server sync on `users`, or keyed by `userId` in DataStore with `UserMigrationDao` remapping.)*
2. **Priority-Ordered Parallel Barcode Resolution (`1 > 2 > 3` in `BarcodeLookupRepository`):**
   - Always resolve with strict priority **Tier 1 (Local Room) > Tier 2 (Home Server) > Tier 3 (Direct Mobile Open Food Facts)**, while running remote tiers in parallel to minimize latency when away from home:
   - **Tier 1 — Local Room `food_items`:** Instant (`< 5 ms`) offline hit for `(userId, barcode)`. Checked first so already-cached items return immediately with zero network traffic and zero external barcode leakage, even when opted out.
   - **Tier 2 (Home Server) & Tier 3 (Direct Mobile OFF) on Tier 1 Miss (when OFF is enabled):**
     - **Server-eligibility gate for Tier 2:** Only launch Tier 2 (`GET /api/v1/diet/barcode/{code}`) when the phone is on the **local network** (Home Wi-Fi / LAN) or connected via **VPN** (i.e., `LocalLan` or `RemoteVpn` is configured & reachable/active). When away from home without VPN (or in standalone local-only mode), skip Tier 2 completely and run **Tier 3 directly** with zero server-probe delay.
     - **Parallel `2 > 3` arbitration (when on LAN or VPN):**
       - Launch Tier 2 (`GET /api/v1/diet/barcode/{code}`) and Tier 3 (`https://world.openfoodfacts.org/api/v2/product/{code}.json`, with `User-Agent: WatchCompanion/<version> (Android)`) concurrently inside a `coroutineScope`.
       - If **Tier 2 returns a hit** → cancel Tier 3 immediately, cache in Room as `SyncState.SYNCED`, and return Tier 2.
       - If **Tier 2 misses/fails** (unreachable, `503` server OFF disabled, or `404`) → take the **Tier 3** result (already in flight or completed), parse `product_name`, `brands`, `serving_size`, and `nutriments` (`energy-kcal`, `proteins`, `carbohydrates`, `fat`, `fiber`, `sugars`, `sodium`/`salt`), cache in Room as `source = "open_food_facts"` + `SyncState.PENDING_PUSH` (so it syncs to the server later), and return Tier 3.
       - If **Tier 3 finishes before Tier 2** → wait for Tier 2 to settle (bounded by the short reachability/request timeout) so Tier 2 always wins whenever the server has a match; if Tier 2 does not return a hit, immediately return the ready Tier 3 result.
   - **Opted Out (`false`):** On a Tier 1 local miss, make zero external Open Food Facts requests and return `BarcodeLookupResult.OffDisabled` with a 1-tap handoff to **Scan Label (OCR)**.
3. **Clear Scanner Feedback & Testing:**
   - Update `diet_scanner_barcode_off_disabled` in `strings.xml` so it reflects that Open Food Facts lookup is turned off for the active profile in Settings.
   - Cover direct OFF fallback (server unreachable & server `503`), `PENDING_PUSH` caching, `status: 0` / `404` handling, and per-profile opt-out with `MockWebServer` JVM unit tests.
