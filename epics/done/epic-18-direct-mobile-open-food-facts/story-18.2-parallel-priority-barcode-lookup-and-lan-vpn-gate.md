# Story 18.2: Priority-Ordered Parallel Barcode Lookup (`1 > 2 > 3`) & LAN/VPN Gate

**Epic:** [Epic 18 — Direct Mobile Open Food Facts Barcode Lookup (Per-Profile Setting)](./README.md)  
**Roadmap Spec:** [`roadmap/done/android_direct_open_food_facts.md`](../../../roadmap/done/android_direct_open_food_facts.md)  
**Status:** `Completed`

## Scope
Upgrade `BarcodeLookupRepository` to support priority-ordered **`1 > 2 > 3`** resolution with a **LAN/VPN eligibility gate** for Tier 2 and **parallel Tier 2 + Tier 3 execution** when on LAN or VPN, caching direct mobile hits as `SyncState.PENDING_PUSH`.

## Implementation Plan & Tasks

1. **LAN / VPN Eligibility & Parallel Arbitration (`BarcodeLookupRepository.kt`, `AppContainer.kt`):**
   - Inject `preferencesRepository`, `bleHandoffController` (or a lightweight LAN/VPN eligibility check using `BleHandoffState` / `ServerEndpointResolver`), and `openFoodFactsClient` into `BarcodeLookupRepository`.
   - Implement exact lookup order:
     1. **Tier 1 — Local Room `food_items`:** Query `dietDao.getFoodByBarcode(userId, cleanCode)`. On hit, return `BarcodeLookupResult.LocalHit` immediately (`< 5 ms`, zero network calls).
     2. **Per-Profile Opt-Out Guard:** Read `preferencesRepository.isOpenFoodFactsEnabled(userId)`. If `false`, return `BarcodeLookupResult.OffDisabled(cleanCode)` immediately (zero network calls).
     3. **Tier 2 Eligibility Gate (LAN or VPN only):**
        - Check whether the device is eligible to reach the home server on **Local LAN** or **VPN** (`BleHandoffState.AtHome` or `BleHandoffState.AwayOnline`, with configured server URLs).
        - If **NOT** on LAN or VPN (e.g., `AwayOffline` or `LocalOnly` / no server configured): skip Tier 2 completely and call **Tier 3 (`openFoodFactsClient.lookup(cleanCode)`)** directly with zero server-probe delay.
     4. **Parallel `2 > 3` Arbitration (when on LAN or VPN):**
        - Inside `coroutineScope`, launch `tier2Deferred = async { lookupOnServer(...) }` and `tier3Deferred = async { openFoodFactsClient.lookup(cleanCode) }` concurrently.
        - Await `tier2Deferred` first (bounded by the existing short LAN/VPN timeout so Tier 2 always has priority over Tier 3):
          - If **Tier 2 returns a hit** → cancel `tier3Deferred`, upsert into Room with `SyncState.SYNCED`, and return `BarcodeLookupResult.RemoteHit`.
          - If **Tier 2 misses/fails** (`404`, `503`, unreachable, or `IOException`) → await `tier3Deferred`:
            - If **Tier 3 returns `Found`** → upsert into Room with `source = "open_food_facts"` and `SyncState.PENDING_PUSH`, and return `BarcodeLookupResult.RemoteHit`.
            - If **Tier 3 returns `NotFound`** → return `BarcodeLookupResult.NotFound`.
            - If **Tier 3 returns `NetworkError`** → return `BarcodeLookupResult.OfflineMiss` (when unreachable) or `BarcodeLookupResult.NetworkError`.

2. **Foreground Sync Trigger (`DietScannerViewModel.kt`):**
   - When `BarcodeLookupResult.RemoteHit` returns a newly cached `SyncState.PENDING_PUSH` food item (from Tier 3), ensure it syncs cleanly to the server during the next foreground sync (and immediately on `confirmAndLog`).

3. **Unit Tests (`BarcodeAndScannerFlowTest.kt`):**
   - Add `MockWebServer` / fake-client tests covering:
     - Tier 1 local hit → 0 network calls to both server and OFF.
     - Opted-out profile → returns `OffDisabled` with 0 network calls.
     - Away without VPN / local-only → skips Tier 2 completely, hits Tier 3 directly, caches as `PENDING_PUSH`, and hits Tier 1 on 2nd scan.
     - On LAN/VPN with both Tier 2 and Tier 3 returning hits (including slow Tier 2 + instant Tier 3) → **Tier 2 wins**, Tier 3 is cancelled, cached as `SYNCED`.
     - On LAN/VPN with Tier 2 returning `503` (server OFF disabled) or `404` and Tier 3 returning hit → **Tier 3 wins**, cached as `PENDING_PUSH`.
     - Both Tier 2 and Tier 3 returning not found → `NotFound`.

## Acceptance Criteria
- [x] Strict priority **`1 > 2 > 3`** is preserved in all timing scenarios.
- [x] Tier 2 is never called when the phone is not on LAN or VPN (zero wasted probe latency).
- [x] Direct mobile Open Food Facts hits are cached in Room with `SyncState.PENDING_PUSH` and sync cleanly to the server later.
- [x] `./gradlew ktlintCheck detekt testDebugUnitTest` passes.

## Evidence & Artifacts
- [`story-18.3-verification.log`](./artifacts/story-18.3-verification.log) — full Android gate including `BarcodeAndScannerFlowTest` (8/8 passing).
