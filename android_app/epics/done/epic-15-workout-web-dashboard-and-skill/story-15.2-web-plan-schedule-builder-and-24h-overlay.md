# Story 15.2: Web Desktop Plan & Weekly Schedule Builder + 24h Synchronized Timeline Workout HR & Calorie Overlays

**Epic:** [Epic 15 — Web Dashboard `/workouts`, 24h Overlays & `watch-health` AI Planner](./README.md)  
**Status:** `Completed`

## Scope
Add the desktop Exercise Catalog, Workout Plan Builder, and Weekly Schedule Editor on `/workouts`, and overlay synced workout windows, high-res HR traces, and reconciled calories onto the 24h synchronized dashboard timeline.

## Tasks
- [x] Build **Exercise & Machine Catalog Editor** on `/workouts`: browse/seed the ~25–30 beginner catalog, add/edit custom machines (`muscle_group`, `target_muscle`, `weight_basis`, `machine_notes`, `form_cues`, and `https://`-validated `demo_video_url` with clickable YouTube preview link).
- [x] Build **Workout Plan & Weekly Split Schedule Builder:**
  - Create/edit manual or AI-generated plans (`name`, `workout_type`, `goal`, `goal_description`, ordered exercises with `purpose`, target sets/reps/weight/rest or cardio duration/HR zone).
  - Visual Mon–Sun weekly split calendar + date-override editor with draft protection against background auto-refresh (`D-016`).
  - Weekly adherence indicator showing completed vs. scheduled days.
- [x] Integrate **24h Synchronized Timeline Overlays:**
  - Render shaded workout activity bands on the 24h intraday HR/Activity timeline with tooltip summary (title, duration, avg/max HR, calories burned + source).
  - Overlay 5s `workout_hr_samples` over the 5-minute `heart_rate_5m` series during workout windows so cardio peaks are clearly visible.
- [x] Verify Biome, `tsc --noEmit`, `html-validate`, and Vitest pass.

## Acceptance Criteria
- Plans and weekly splits edited on desktop sync down to Android cleanly on next pull without overwriting unsaved desktop drafts during auto-refresh.
- Workout windows and live HR peaks render accurately on the 24h synchronized timeline.

## Evidence & Artifacts
- [`artifacts/story-15.1-15.2-frontend-checks.txt`](./artifacts/story-15.1-15.2-frontend-checks.txt) — `tsc --noEmit`, Biome, `html-validate`, Vitest (`15/15`), and Vite production build passing.
