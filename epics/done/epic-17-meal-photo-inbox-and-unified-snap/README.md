# Epic 17: Unified Snap / Scan & Meal Photo Inbox (Multi-Angle + GPS + AI Skill)

**Status:** `Completed`

## Goal
Replace fragmented Diet capture buttons (`Barcode`, `Label OCR`, `Photo / VLM`, `AI Text`) with a single **Google-Translate-style `Snap / Scan`** workflow and an offline-first **Meal Photo Inbox**:
1. **Minimal Diet Tab Actions:** Keep Quick Actions to just **`Snap / Scan`** and **`1-Tap`** (removing `AI Text` and separate scanner chips).
2. **Smart-Cascade Camera & Gallery (`Snap / Scan`):** Live barcode detection + shutter + **`Gallery`** button side by side. On any snapped photo or single gallery image: **Barcode** → offline **Nutrition Label OCR** (with *Save to Pending Instead*) → **Pending Meal Photo** (zero waiting). Multiple photos snapped in one session or imported/shared together share a `meal_group_uuid` so they are treated as **1 meal (multiple angles)**.
3. **Android Share Sheet (`Share → LocalVitals`):** Register `ACTION_SEND` / `ACTION_SEND_MULTIPLE` (`image/*`), copy sandboxed URIs immediately, and show an **Import Meal Photo(s)** sheet pre-filled with EXIF eaten time (editable) and auto-inferred meal slot (editable).
4. **GPS Location Tracking:** Capture current GPS on in-app snaps (and EXIF GPS on imported/shared photos when available) so both Android, Web, and the `watch-health` skill provide a **Google Maps** link (`lat,lon`) for recalling where the meal was eaten.
5. **Unified In-Slot Diet Timeline & Meal Detail Gallery:** Show pending meals directly inside their assigned slot (`Breakfast`, `Lunch`, `Dinner`, `Snack`) with a `Pending` badge, and once processed by the `watch-health` skill, let users tap any logged meal to browse all angle photos (and discard any photo) alongside full calories/macros on both Android and Web `/diet`.

## Storyboard — Capture, Sync & AI Skill Processing

```mermaid
flowchart TD
    DIET["Diet Tab<br/>Quick Actions: Snap / Scan · 1-Tap"] --> SNAP["Snap / Scan (CameraX + Gallery)"]
    SHARE["Android Share Sheet<br/>(ACTION_SEND / SEND_MULTIPLE)"] --> SHEET["Import Meal Sheet<br/>EXIF Time (editable) · Auto Slot (editable)"]
    SNAP -->|"1. Barcode"| LOG["Confirm & Log Immediately"]
    SNAP -->|"2. Label OCR (Offline)"| LOG
    SNAP -->|"3. Meal Photo(s) + GPS"| PEND["Pending Meal (1 meal_group_uuid)<br/>Shown inside Lunch / Dinner slot"]
    SHEET --> PEND
    PEND -->|"Foreground Sync + JPEG Upload"| SRV["Backend Server<br/>pending_meal_photos + data/meal_photos/"]
    SRV -->|"watch-health skill: list -> get-image -> resolve"| ENTRY["Logged MealEntry + Attached Angle Photos"]
    ENTRY -->|"Pull Sync / Web /diet"| VIEW["Tap Meal -> Browse Photos, 📍 Google Maps, Discard Photo & Macros"]
```

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 17.1](./story-17.1-backend-schema-sync-and-photo-api.md) | Backend `PendingMealPhoto` Schema, Mobile Sync & Photo REST API | `[x]` Completed |
| [Story 17.2](./story-17.2-android-room-v4-storage-gps-and-image-sync.md) | Android Room `v4`, Local Photo Storage, GPS Importer & Foreground Image Sync | `[x]` Completed |
| [Story 17.3](./story-17.3-android-unified-snap-scan-and-share-sheet.md) | Unified `Snap / Scan` Smart Cascade, Remove `AI Text` & Android Share Sheet | `[x]` Completed |
| [Story 17.4](./story-17.4-android-in-slot-pending-meals-and-detail-gallery.md) | In-Slot Pending Meals, Editable Time/Slot, GPS Map Pin & Logged Meal Photo Gallery | `[x]` Completed |
| [Story 17.5](./story-17.5-web-diet-photos-watch-health-skill-and-verification.md) | Web `/diet` Photo Viewer/Delete, `watch-health` Skill Workflow & Full Verification | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)

Run across backend (`uv run pytest`, `black`, `ruff`, `mypy`), frontend (`npx vitest run`, `biome check`, `npm run build`), and Android (`./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`):
- [x] **Backend Schema, Sync & API:** Unit/API tests verify `PendingMealPhoto` CRUD, `meal_group_uuid` grouping, JPEG upload/download validation, multi-UUID `resolve` into 1 `MealEntry` with `photo_uuids` + `latitude`/`longitude`, soft-delete file removal, and `mobile/push` + `mobile/pull` LWW round-trip.
- [x] **Android Room `v4` & Importer:** Unit tests verify `MIGRATION_3_4`, `MealPhotoImporter` EXIF `DateTimeOriginal` parsing, auto meal-slot inference across time ranges, `mealGroupUuid` batch grouping, and `DietSyncHandler` JPEG upload sync.
- [x] **Android UI & Smart Cascade:** Unit/Compose tests verify 2-button `DietQuickActionsRow`, `AI Text` removal, smart-cascade branching (Barcode → Label OCR → Pending Meal), Share Sheet Recents-replay guard, in-slot pending meal rendering, and logged meal detail photo gallery + discard.
- [x] **Web & Skill:** Vitest/Biome/build pass for `/diet` photo viewer & delete, and `watch_api.py diet pending` commands pass unit/contract tests.

## User Acceptance Criteria (On-Device APK Testing)

Install the Epic 17 APK on your Android 15–17 phone and verify:
- [ ] **Clean Diet Tab:** Quick Actions show only **Snap / Scan** and **1-Tap** (no AI Text or separate Barcode/OCR chips).
- [ ] **Unified Snap / Scan:** Pointing at a barcode looks it up; snapping a nutrition label reads it offline; snapping 2–3 angles of your lunch saves them as **1 pending meal** with current GPS coordinates and zero waiting.
- [ ] **Gallery & Share Sheet:** Picking images from the Gallery button inside `Snap / Scan`, or tapping **Share → LocalVitals** from Camera/Google Photos, opens the **Import Meal** sheet with EXIF eaten time & auto-inferred meal slot (both editable).
- [ ] **In-Slot Pending & Logged Meal Detail:** Pending meals appear inside their assigned slot (`Lunch`, `Dinner`, etc.) with a `Pending` badge and tappable **Map** pin. After resolving via `watch-health` skill at home, tapping the logged meal lets you browse all angle photos, open Google Maps, discard any photo, and inspect/edit macros.
- [ ] **Web Dashboard `/diet`:** Logged meals display photo thumbnails (`+N`), a clickable photo viewer modal with **Delete Photo**, and a **Google Maps** link.

## Out of Scope
- On-device VLM inference (visual nutrition estimation is performed via the `watch-health` skill on the user's home/desktop AI session).
- `ACTION_VIEW` ("Open with") registration (intentionally omitted so LocalVitals does not hijack default image viewing).
