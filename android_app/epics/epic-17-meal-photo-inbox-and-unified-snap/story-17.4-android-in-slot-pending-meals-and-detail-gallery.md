# Story 17.4: In-Slot Pending Meals, Editable Time/Slot, GPS Map Pin & Logged Meal Photo Gallery

**Epic:** [Epic 17 — Unified Snap / Scan & Meal Photo Inbox](./README.md)  
**Roadmap Spec:** [`roadmap/android_meal_photo_inbox.md`](../../../roadmap/android_meal_photo_inbox.md)  
**Status:** `Completed`

## Scope
Render pending meals directly inside their assigned `MealSlotCard` (`Breakfast`, `Lunch`, `Dinner`, `Snack`) on the `Diet` tab as grouped multi-angle items with a `Pending` badge and Google Maps pin, and upgrade the logged meal detail/edit sheet so tapping any processed meal lets the user browse all attached angle photos (and discard any photo) alongside full nutrition details.

## Implementation Plan & Tasks

1. **ViewModel State & Group Actions (`DietTodayViewModel.kt`, `LogsScreen.kt`, `WatchNavHost.kt`):**
   - Observe `observePendingMealPhotosForDate(userId, selectedDate)` and group by `(mealType, mealGroupUuid)` into `pendingGroupsBySlot: Map<MealSlot, List<PendingMealGroup>>` (each group holding its angle photos, eaten time, and optional GPS coordinates).
   - Observe `observeLoggedMealPhotosForDate(userId, selectedDate)` into `photosByEntryUuid: Map<String, List<PendingMealPhotoEntity>>`.
   - Add actions:
     - `updatePendingGroupSlot(groupUuid, newSlot)`
     - `updatePendingGroupTime(groupUuid, hour, minute)`
     - `discardMealPhoto(clientUuid)` (deletes local JPEG + soft-deletes row + triggers sync)
     - `photoFileFor(clientUuid): File?`

2. **In-Slot Pending Meals UI (`DietTodayContent.kt`, `MealPhotoDialogs.kt`):**
   - Inside each `MealSlotCard` (`Breakfast`, `Lunch`, `Dinner`, `Snack`), render any `PendingMealGroup` rows alongside logged `MealEntryEntity` rows:
     - Thumbnail of the first angle + `+N` badge when multiple angles exist.
     - Clear **`Pending`** / **`Not processed`** status badge, eaten time (`HH:mm`), and subtle **`📍 Map`** indicator when GPS coordinates exist.
   - Tapping a pending meal opens a **Pending Meal Sheet** where the user can:
     - Swipe/browse all angle photos and tap **Discard Photo** on any individual angle.
     - Change the **Meal Slot** (`Breakfast`, `Lunch`, `Dinner`, `Snack`).
     - Edit the **Eaten Time** via Material 3 `TimePicker`.
     - Tap **Open in Google Maps** (`Intent(ACTION_VIEW, Uri.parse("geo:$lat,$lon?q=$lat,$lon"))`) when GPS coordinates exist.

3. **Processed Meal Detail & Photo Carousel (`DietTodayContent.kt`, `MealPhotoDialogs.kt`):**
   - On each logged `MealEntryEntity` row in `MealSlotCard`, show the attached food thumbnail (`+N` badge if multiple angles).
   - When the user taps a logged meal, upgrade the meal detail/edit sheet to display:
     - A **scrollable photo carousel / gallery** of all attached angle photos with per-photo **Discard Photo**.
     - A tappable **📍 Open in Google Maps** chip when coordinates exist.
     - Full nutrition breakdown (**Calories**, **Protein**, **Carbs**, **Fat**, plus optional Fiber/Sugar/Sodium), serving size, eaten time, and existing quantity/slot/delete controls.

4. **Tests & Verification:**
   - Add unit/Compose tests for `DietTodayViewModel` group slot/time updates, photo discard, and in-slot pending + processed meal rendering.
   - Run `./gradlew ktlintFormat` and `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- [x] Pending meals appear inside their assigned meal slot card (`Breakfast`, `Lunch`, `Dinner`, `Snack`) with a `Pending` badge and multi-angle `+N` count.
- [x] Tapping a pending meal allows browsing/discarding angle photos, editing slot & eaten time, and opening Google Maps when GPS is present.
- [x] Tapping a processed/logged meal lets the user browse all attached angle photos, open Google Maps, discard any photo, and inspect/edit calories and macros.
- [x] Full Android verification gate passes.

## Evidence & Artifacts
- [story-17.4-in-slot-pending-and-gallery.md](./artifacts/story-17.4-in-slot-pending-and-gallery.md)
