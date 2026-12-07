# Story 10.3: Front-of-Pack / Meal Photo Identification & VLM Fallback

**Epic:** [Epic 10 — Android CameraX Barcode, EN/JP Nutrition Facts OCR & Vision AI](./README.md)  
**Status:** `Completed`

## Scope
Implement the `Photo / VLM` mode in `DietScannerScreen` for front-of-package products (e.g., vending machine bottles) and unlabelled plated meals using on-device ML Kit OCR product matching first and falling back to the home-server VLM (`POST /api/v1/diet/estimate-photo`).

## Tasks
- [x] Implement Tier 1 on-device OCR brand/volume matcher: extract visible brand/product text and volume (`ml` / `g`) from front-of-pack photos via ML Kit Text Recognition and rank matches against local Room `food_items`.
- [x] Implement Tier 2 Vision AI fallback: resize/compress captured photo (`<= 1024px` WebP/JPEG, stripped EXIF) and send to `POST /api/v1/diet/estimate-photo` (self-hosted Ollama/llama.cpp VLM or opt-in cloud Vision API configured on the home server).
- [x] Display an editable confirmation card showing confidence badge, detected item(s), serving size, kcal, and macros, with a clean offline/unconfigured fallback prompting manual entry or Label OCR.
- [x] Write unit tests for OCR brand/volume extraction, image compression bounds, and `MockWebServer` VLM confirmation/error states.

## Acceptance Criteria
- Front-of-pack items already in `food_items` match offline via on-device OCR without calling the VLM.
- Plated meal photos return an editable confirmation card before anything is written to `meal_entries`.

## Evidence & Artifacts
- [Full verification gate log (`ktlintCheck`, `detekt`, `testDebugUnitTest` 182/182, `lintDebug`, `assembleDebug`)](./artifacts/story-10.1-10.3-verification.log)
