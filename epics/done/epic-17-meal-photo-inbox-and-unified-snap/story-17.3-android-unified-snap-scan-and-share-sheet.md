# Story 17.3: Unified `Snap / Scan` Smart Cascade, Remove `AI Text` & Android Share Sheet

**Epic:** [Epic 17 — Unified Snap / Scan & Meal Photo Inbox](./README.md)  
**Roadmap Spec:** [`roadmap/android_meal_photo_inbox.md`](../../../roadmap/android_meal_photo_inbox.md)  
**Status:** `Completed`

## Scope
Simplify the `Diet` tab Quick Actions to `Snap / Scan` and `1-Tap` (removing `AI Text` and separate Barcode/OCR chips), unify `DietScannerScreen` into a Google-Translate-style smart-cascade camera with a `Gallery` picker beside the shutter, and add sandboxed Android Share Sheet import (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`) with an interactive **Import Meal Photo(s)** confirmation sheet for eaten time and meal slot.

## Implementation Plan & Tasks

1. **Streamline `Diet` Tab & Remove `AI Text` (`DietTodayContent.kt`, `FoodPickerScreen.kt`, `WatchNavHost.kt`, `strings.xml`):**
   - Reduce `DietQuickActionsRow` to 2 primary buttons: **`Snap / Scan`** and **`1-Tap`**.
   - Remove `AI Text` tab from `FoodPickerScreen` (leaving `Smart`, `Combos`, `Manual`) and remove unused `AI Text` parameters/wire-up.
   - Externalize all new user-facing strings in `res/values/strings.xml` (`AD-007`).

2. **Unified Google-Translate-Style `Snap / Scan` (`DietScannerScreen.kt`, `DietScannerViewModel.kt`, `DietScannerCameraPreview.kt`):**
   - Remove separate `Barcode` / `Photo / VLM` / `Label OCR` mode tabs from `DietScannerScreen`.
   - Maintain a session `mealGroupUuid` so multiple photos snapped in one session attach to **1 pending meal** (different angles).
   - Keep live CameraX barcode scanning active in the preview, and place **`Snap Photo`** and **`Gallery`** (`PickMultipleVisualMedia`) buttons side by side at the bottom.
   - Implement the smart cascade on any snapped `Bitmap` or single picked gallery image:
     1. Run ML Kit `BarcodeScanning` on the bitmap → if found, look up local library / Open Food Facts & show confirm card.
     2. If no barcode → run offline ML Kit Latin + Japanese OCR + `NutritionLabelParser` → if `kcal != null && matchedFieldCount >= 2`, show pre-filled macro confirm card with a **"Save to Pending Instead"** action.
     3. Otherwise (**Meal Photo**) → save under the session's `mealGroupUuid` with current GPS coordinates (or EXIF time/GPS for gallery), increment saved angle counter (`"Saved N angle(s) · Done"`), and trigger foreground sync.
   - When multiple gallery images are picked, batch-save them together under 1 `mealGroupUuid` straight into Pending Meal Photos.

3. **Android Share Sheet & Import Confirmation Sheet (`AndroidManifest.xml`, `MainActivity.kt`, `WatchNavHost.kt`, `ShareImportSheet.kt`):**
   - Register `ACTION_SEND` and `ACTION_SEND_MULTIPLE` for `image/*` on `MainActivity` (do not register `ACTION_VIEW`).
   - Guard against Recents replay (`Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`) and fall back to `intent.clipData` when `EXTRA_STREAM` is absent.
   - Immediately copy/stage incoming `content://` URIs on `Dispatchers.IO` (while `FLAG_GRANT_READ_URI_PERMISSION` is valid), read EXIF `DateTimeOriginal` & GPS, and navigate to `TopLevelTab.DIET`.
   - Display a modal **Import Meal Photo(s) Sheet** showing:
     - Thumbnails of the shared photo(s) (grouped as 1 meal).
     - **Eaten Time** pre-filled from EXIF (or now) with a tappable Material 3 `TimePicker`.
     - **Meal Slot** chips (`Breakfast`, `Lunch`, `Dinner`, `Snack`) auto-inferred from the eaten time (updating if time changes, or overridable by tapping a chip).
     - **Save to Pending** (commits `PendingMealPhotoEntity` rows + triggers foreground sync) and **Cancel** (cleans up staged temp files).

4. **Tests & Verification:**
   - Update/add unit & Compose tests for smart-cascade branching, `AI Text` removal, and Share Sheet intent parsing / Recents guard.
   - Run `./gradlew ktlintFormat` and `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- [x] `Diet` tab Quick Actions show only `Snap / Scan` and `1-Tap`; `AI Text` is removed from `FoodPicker`.
- [x] `Snap / Scan` camera runs live barcode detection + shutter + Gallery picker with the Barcode → Label OCR → Pending Meal smart cascade and multi-angle `mealGroupUuid` grouping.
- [x] Sharing 1 or multiple images from Camera/Google Photos opens LocalVitals on the `Diet` tab with the Import Meal confirmation sheet allowing time & slot edits before saving.
- [x] Full Android verification gate passes.

## Evidence & Artifacts
- [story-17.3-unified-snap-and-share.md](./artifacts/story-17.3-unified-snap-and-share.md)
