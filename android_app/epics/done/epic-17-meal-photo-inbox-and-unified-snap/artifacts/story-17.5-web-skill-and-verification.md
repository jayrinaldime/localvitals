# Story 17.5 Verification Evidence

- **Web Dashboard `/diet`:** Added `photo_uuids`, `latitude`, `longitude` on `MealEntryDto` (`types.ts`), `mealPhotoImageUrl` & `useDeleteMealPhoto` (`client.ts`), and thumbnail (`+N`), Google Maps link, and Photo Viewer modal with **Delete Photo** (`DietPage.tsx`).
  - `npx vitest run`: **15 passed** (5 files)
  - `npx @biomejs/biome check src/`: **Passed** (45 files)
  - `npm run build` (`tsc --noEmit && vite build`): **Passed**
- **`watch-health` Skill:** Added `diet pending {list,get-image,resolve,dismiss,delete}` to `skills/watch-health/scripts/watch_api.py` and documented in `skills/watch-health/SKILL.md`.
  - `uv run black --check`, `uv run ruff check`, `uv run mypy` on `watch_api.py`: **Passed**.
- **Cross-Repo Docs & Roadmap:** Updated `decisions.md` (`D-025`), `android_app/docs/decisions.md` (`AD-026`), `android_app/docs/notes.md`, archived `roadmap/android_meal_photo_inbox.md` → `roadmap/done/android_meal_photo_inbox.md`, and updated `roadmap/README.md`.
