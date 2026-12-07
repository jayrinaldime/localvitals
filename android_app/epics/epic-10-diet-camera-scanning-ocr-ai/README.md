# Epic 10: Android CameraX Barcode, EN/JP Nutrition Facts OCR & Vision AI

**Status:** `Completed`

## Goal
Deliver zero-friction item scanning on `android_app/` via a unified CameraX screen supporting **UPC/EAN/JAN-13 Barcode Scanning** (tiered Local Catalog → Open Food Facts → local cache), **English & Japanese (`栄養成分表示`) Nutrition Facts Label OCR**, and **Front-of-Pack / Meal Photo Identification** (on-device ML Kit Text Recognition + home-server Ollama / opt-in VLM fallback) with editable confirmation cards.

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 10.1](./story-10.1-barcode-scanner-and-tiered-off-lookup.md) | Barcode Scanner (`UPC`/`EAN`/`JAN-13`) & Tiered Open Food Facts Lookup | `[x]` Completed |
| [Story 10.2](./story-10.2-nutrition-facts-ocr-en-jp.md) | Multi-Language Nutrition Facts Label OCR (English & Japanese) | `[x]` Completed |
| [Story 10.3](./story-10.3-front-of-pack-photo-and-vlm-fallback.md) | Front-of-Pack / Meal Photo Identification & VLM Fallback | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)
- [x] `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug` passes.
- [x] Pure Kotlin parser unit tests verify Japanese (`エネルギー`, `たんぱく質`, `脂質`, `炭水化物`, `食塩相当量`) and English Nutrition Facts OCR text fixtures across varied layouts and decimal formats.
- [x] `MockWebServer` tests verify tiered barcode lookup (`Local hit → no network` vs. `Local miss → Server/OFF → cached into food_items`) and VLM photo estimation confirmation flow.

## User Acceptance Criteria (On-Device APK Testing)
- [ ] Scan a packaged snack/drink barcode (UPC/EAN/JAN-13) → verify instant local cache hit on second scan (even in Airplane Mode).
- [ ] Scan a Japanese (`栄養成分表示`) or English back-of-pack nutrition label → verify kcal, protein, carbs, and fat auto-populate into the editable confirmation card and save to `food_items`.
- [ ] Snap a front-of-bottle or plated meal photo → confirm OCR matching or home-server VLM confirmation card logs cleanly.
