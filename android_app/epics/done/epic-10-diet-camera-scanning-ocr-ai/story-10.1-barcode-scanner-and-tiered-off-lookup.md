# Story 10.1: Barcode Scanner (`UPC`/`EAN`/`JAN-13`) & Tiered Open Food Facts Lookup

**Epic:** [Epic 10 — Android CameraX Barcode, EN/JP Nutrition Facts OCR & Vision AI](./README.md)  
**Status:** `Completed`

## Scope
Build the unified CameraX scanner shell (`Barcode` | `Photo / VLM` | `Label OCR` mode pills) and implement on-device ML Kit Barcode Scanning (`UPC-A`, `UPC-E`, `EAN-8`, `EAN-13`, `JAN-13`) with tiered local-first resolution and automatic local caching into `food_items`.

## Tasks
- [x] Add CameraX (`camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view`) and ML Kit Barcode Scanning dependencies to `android_app/app/build.gradle.kts` (plus runtime `CAMERA` permission rationale flow).
- [x] Build `DietScannerScreen` with 3-mode pill switcher (`Barcode` | `Photo / VLM` | `Label OCR`), viewfinder overlay, torch toggle, and bottom editable confirmation card.
- [x] Implement `BarcodeLookupRepository` tiered pipeline:
  1. Query local Room `food_items` by `barcode` (instant offline hit).
  2. On miss (when online), call `GET /api/v1/diet/barcode/{code}` (Open Food Facts lookup on home server) and cache the returned product into local Room `food_items`.
  3. On unknown barcode or offline miss, offer 1-tap switch to **`Label OCR`** (pre-attaching the scanned `barcode` so the newly OCR'd item is saved under that barcode for future 1-tap scans).
- [x] Write unit tests with `MockWebServer` and fake barcode fixtures verifying Tier 1 offline hit, Tier 2 cache-on-fetch, and unknown-barcode handoff to Label OCR.

## Acceptance Criteria
- Previously scanned barcodes resolve offline in `< 200 ms` with zero network calls.
- Newly resolved Open Food Facts items are saved into `food_items` and synced to the home server.

## Evidence & Artifacts
- [Full verification gate log (`ktlintCheck`, `detekt`, `testDebugUnitTest` 182/182, `lintDebug`, `assembleDebug`)](./artifacts/story-10.1-10.3-verification.log)
