# Story 17.5: Web `/diet` Photo Viewer/Delete, `watch-health` Skill Workflow & Full Verification

**Epic:** [Epic 17 — Unified Snap / Scan & Meal Photo Inbox](./README.md)  
**Roadmap Spec:** [`roadmap/android_meal_photo_inbox.md`](../../../roadmap/android_meal_photo_inbox.md)  
**Status:** `Completed`

## Scope
Display attached meal photo thumbnails, Google Maps links, and photo deletion in the Web Dashboard (`/diet`), add the grouped multi-angle `diet pending` workflow to the `watch-health` skill (`watch_api.py` + `SKILL.md`), run all verification suites, and update project documentation, decisions, and roadmap archive.

## Implementation Plan & Tasks

1. **Web Dashboard `/diet` Photo Viewer & Delete (`web_dashboard/frontend/`):**
   - Update `MealEntryDto` in `src/api/types.ts` with `photo_uuids?: string[]`, `latitude?: number | null`, and `longitude?: number | null`.
   - Add `mealPhotoImageUrl(...)` and `useDeleteMealPhoto()` (`DELETE /api/v1/diet/pending-photos/{uuid}`) in `src/api/client.ts`.
   - Update `src/pages/DietPage.tsx`:
     - Show clickable photo thumbnail(s) (`+N` badge) next to each logged meal name and a Google Maps link when coordinates are available.
     - Clicking a thumbnail opens a **Meal Photo Viewer Modal** to browse all angle photos, open Google Maps, and click **Delete Photo** (invalidating `diet-day` & `meta` queries).

2. **`watch-health` Skill (`skills/watch-health/scripts/watch_api.py`, `skills/watch-health/SKILL.md`):**
   - Add `diet pending` subcommands to `watch_api.py`:
     - `diet pending list [--status pending|logged|dismissed|all]` — returns pending photos grouped by `meal_group_uuid` with capture time, meal slot, and `maps_url` (`https://maps.google.com/?q=lat,lon`).
     - `diet pending get-image <client_uuid> [--out PATH]` — downloads JPEG locally and prints the file path for visual AI inspection (`read_file`).
     - `diet pending resolve <uuid1> [<uuid2> ...] --meal lunch --name "..." --kcal N --carbs N --protein N --fat N [--serving "..."] [--date YYYY-MM-DD] [--notes "..."]` — logs 1 combined `MealEntry` for all angles at the original capture timestamp.
     - `diet pending dismiss <client_uuid>` / `diet pending delete <client_uuid>`.
   - Update `SKILL.md` with the step-by-step workflow (list pending groups → download images one by one → visually inspect & check Maps location if helpful → resolve 1 or multiple angles into a single meal).

3. **Full Cross-Repo Verification & Docs:**
   - Backend: `uv run pytest`, `uv run black --check`, `uv run ruff check`, `uv run mypy`.
   - Frontend: `cd web_dashboard/frontend && npx vitest run && npx @biomejs/biome check src/ && npm run build`.
   - Android: `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.
   - Append numbered decisions to `decisions.md` (`D-XXX`) and `android_app/docs/decisions.md` (`AD-XXX`), update `android_app/docs/notes.md`, archive `roadmap/android_meal_photo_inbox.md` to `roadmap/done/`, and update `roadmap/README.md`.

## Acceptance Criteria
- [x] Web Dashboard `/diet` renders logged meal photo thumbnails (`+N`), Google Maps links, and a working Photo Viewer modal with **Delete Photo**.
- [x] `watch-health` skill lists grouped pending meals with Google Maps links, downloads images one by one, and resolves multiple angles into a single `MealEntry`.
- [x] All backend, frontend, and Android verification gates pass.
- [x] Docs, decisions, and roadmap archive are updated and Epic 17 statuses are synchronized across all 3 index files.

## Evidence & Artifacts
- [story-17.5-web-skill-and-verification.md](./artifacts/story-17.5-web-skill-and-verification.md)
