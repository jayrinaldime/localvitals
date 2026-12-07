# Story 13.1: 5th `Workout` Nav Tab, Weekly Split Schedule, Goal/Why Card & Readiness Nudge

**Epic:** [Epic 13 — Android `Workout` Tab, Weekly Split Schedule & Active Session Checklist](./README.md)  
**Status:** `Completed`

## Scope
Add **Workout** as a 5th destination in `FloatingNavPill`, build `WorkoutHomeScreen` with the Mon–Sun weekly split strip (plus date overrides), Plan Goal/Why card, recovery-aware Readiness Nudge banner, active-session Resume banner, and quick-start actions.

## Tasks
- [ ] Add `Workout` destination to `FloatingNavPill` and top-level Compose navigation (`Today · Workout · Logs · Watch · Settings`), keeping all labels in `strings.xml` (`AD-007`) and matching `WatchTheme.colors.*` tokens.
- [ ] Implement pure-Kotlin `WorkoutScheduleResolver` (resolving `date_override` over `weekly` `day_of_week`, handling explicit `NULL` Rest Days and multi-slot days) and `ReadinessNudgeEvaluator` (flagging elevated Resting HR `+2σ` above baseline or short sleep `< 5h` from existing local telemetry).
- [ ] Build `WorkoutHomeViewModel` + `WorkoutHomeScreen`:
  - Mon–Sun weekly split strip with tap-to-preview and **Edit Split** mode (assign/cycle plans per weekday or set a one-off calendar date override).
  - Dismissible non-blocking **Readiness Nudge** banner when recovery telemetry is low.
  - Selected day's **Scheduled Workout Card** showing workout type badge, `Goal: <goal>` badge, plain-English `goal_description`, exercise preview list, and **`Start Scheduled <Plan>`** CTA.
  - **Resume Active Session** banner (`X/Y completed`) when an unfinished session (`end_ts_utc IS NULL`) exists, plus ad-hoc **Live Cardio** / **Quick Lift** shortcuts.
- [ ] Write JVM unit tests for `WorkoutScheduleResolver`, `ReadinessNudgeEvaluator`, and `WorkoutHomeViewModel`.

## Acceptance Criteria
- Switching weekdays previews the right plan (or Rest Day) and `date_override` takes precedence over recurring weekly slots.
- All edits write immediately to Room (`PENDING_PUSH`) and trigger non-blocking foreground sync.

## Evidence & Artifacts
- [`artifacts/story-13.1-13.3-verification.log`](./artifacts/story-13.1-13.3-verification.log) (`ktlintCheck`, `detekt`, `testDebugUnitTest` 193/193, `lintDebug`, `assembleDebug`)
