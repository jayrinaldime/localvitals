# Story 18.1: Per-Profile Open Food Facts Preference & Direct Open Food Facts HTTP Client

**Epic:** [Epic 18 — Direct Mobile Open Food Facts Barcode Lookup (Per-Profile Setting)](./README.md)  
**Roadmap Spec:** [`roadmap/done/android_direct_open_food_facts.md`](../../../roadmap/done/android_direct_open_food_facts.md)  
**Status:** `Completed`

## Scope
Add per-profile persistence for the `open_food_facts_enabled` setting (opt-in / enabled by default, opt-out per profile) and implement a testable, standalone `OpenFoodFactsClient` for querying Open Food Facts v2 directly from Android.

## Implementation Plan & Tasks

1. **Per-Profile Preference (`PreferencesRepository.kt`, `SettingsViewModel.kt`):**
   - Store opted-out profile IDs (or per-profile boolean map, e.g., `openFoodFactsDisabledUserIds: Set<Long>` / helper `isOpenFoodFactsEnabled(userId: Long): Boolean` returning `true` by default) in `AppPreferences` / `PreferencesRepository`.
   - Add `setOpenFoodFactsEnabled(userId: Long, enabled: Boolean)` and `migrateOpenFoodFactsPreference(fromUserId: Long, toUserId: Long)` so linking an offline profile (`OFFLINE_USER_ID = -1L`) to a server profile preserves the user's opt-out choice.
   - Expose `isOpenFoodFactsEnabled(userId)` cleanly for both `BarcodeLookupRepository` and `SettingsViewModel`.

2. **Direct Open Food Facts HTTP Client (`data/diet/OpenFoodFactsClient.kt`):**
   - Define `OpenFoodFactsClient` interface + `OpenFoodFactsLookupResult` sealed interface (`Found`, `NotFound`, `NetworkError`, `HttpError`).
   - Implement `HttpOpenFoodFactsClient` using OkHttp + `kotlinx.serialization.json.Json` (`ignoreUnknownKeys = true`):
     - Endpoint: `GET {baseUrl}/api/v2/product/{code}.json` (injectable `baseUrl` defaulting to `https://world.openfoodfacts.org` for `MockWebServer` unit tests).
     - Header: polite `User-Agent: WatchCompanion/<versionName> (Android)` per Open Food Facts API guidelines.
     - Timeouts: `6s` connect/read timeout so mobile lookups never hang indefinitely.
     - Parse `status`, `product.product_name`, `product.brands`, `product.serving_size`, `product.serving_quantity`, and `product.nutriments`:
       - `kcal`: `energy-kcal_serving` → `energy-kcal_100g` → `energy-kj_serving / 4.184` → `energy-kj_100g / 4.184`.
       - `proteinG`, `carbsG`, `fatG`, `fiberG`, `sugarG`: `*_serving` → `*_100g`.
       - `sodiumMg`: `sodium_serving * 1000` → `sodium_100g * 1000` → `salt_serving * 393.4` → `salt_100g * 393.4`.
   - Wire `openFoodFactsClient` in `DefaultAppContainer`.

3. **Unit Tests:**
   - Extend `PreferencesRepositoryTest.kt` to verify default `true`, independent per-profile opt-out/opt-in, and `-1L → serverUserId` migration.
   - Add `OpenFoodFactsClientTest.kt` using `MockWebServer` to verify `User-Agent` header, full nutriment parsing (serving vs 100g, kJ fallback, salt→sodium conversion), `status == 0` / `404` → `NotFound`, `500` → `HttpError`, and `IOException` → `NetworkError`.

## Acceptance Criteria
- [x] `openFoodFactsEnabled` defaults to `true` for every profile and persists independently per `userId`.
- [x] Linking an offline profile (`-1L`) to a server profile preserves its Open Food Facts preference.
- [x] `HttpOpenFoodFactsClient` parses real Open Food Facts v2 JSON payloads cleanly with zero real network calls in tests.
- [x] `./gradlew ktlintCheck detekt testDebugUnitTest` passes.

## Evidence & Artifacts
- [`story-18.1-verification.log`](./artifacts/story-18.1-verification.log) — `./gradlew ktlintCheck detekt testDebugUnitTest` passing output (`PreferencesRepositoryTest`: 7/7, `OpenFoodFactsClientTest`: 5/5).
