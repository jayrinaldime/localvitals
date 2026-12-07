# Story 10.2: Multi-Language Nutrition Facts Label OCR (English & Japanese)

**Epic:** [Epic 10 — Android CameraX Barcode, EN/JP Nutrition Facts OCR & Vision AI](./README.md)  
**Status:** `Completed`

## Scope
Add on-device ML Kit Text Recognition (Latin + Japanese scripts) and a deterministic, unit-tested `NutritionLabelParser` that extracts calories, protein, carbs, fat, fiber, sugar, sodium, and serving size from English and Japanese (`栄養成分表示`) nutrition labels into an editable confirmation card.

## Tasks
- [x] Add ML Kit Text Recognition dependencies (`text-recognition` + `text-recognition-japanese`) to `android_app/app/build.gradle.kts`.
- [x] Implement pure Kotlin `NutritionLabelParser` under `domain/`:
  - **English patterns:** `Calories` / `Energy`, `Protein`, `Total Carbohydrate` / `Carbs`, `Total Fat`, `Dietary Fiber`, `Total Sugars`, `Sodium`, `Serving size`.
  - **Japanese patterns (`栄養成分表示`):** `エネルギー` (`kcal`), `たんぱく質` / `蛋白質`, `脂質`, `炭水化物` (`糖質` / `食物繊維`), `食塩相当量` (converting salt `g` to `sodium_mg` via `× 393.4`), per-pack (`1包装当たり` / `1個当たり`) vs. per-100g (`100g当たり`).
  - Handle full-width numerals (`０-９`), OCR decimal noise, and missing optional fields gracefully.
- [x] Wire `Label OCR` mode in `DietScannerScreen` to capture a frame, run on-device ML Kit OCR, highlight parsed fields in the editable confirmation card, and save to `food_items` (attaching any scanned `barcode` if handed off from Story 10.1) + log to the selected meal.
- [x] Write comprehensive JUnit 5 fixture tests covering at least 10 realistic English and Japanese nutrition label OCR text dumps.

## Acceptance Criteria
- Label OCR works 100% offline with zero external network calls.
- Both English and Japanese (`栄養成分表示`) labels accurately pre-fill the confirmation card and allow manual tweaks before saving.

## Evidence & Artifacts
- [Full verification gate log (`ktlintCheck`, `detekt`, `testDebugUnitTest` 182/182, `lintDebug`, `assembleDebug`)](./artifacts/story-10.1-10.3-verification.log)
