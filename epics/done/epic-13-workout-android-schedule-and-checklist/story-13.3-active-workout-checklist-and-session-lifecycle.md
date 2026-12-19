# Story 13.3: Active Scheduled Workout Checklist (Non-Linear Execution, Remaining Counter & Session Save)

**Epic:** [Epic 13 — Android `Workout` Tab, Weekly Split Schedule & Active Session Checklist](./README.md)  
**Status:** `Completed`

## Scope
Build the Active Scheduled Workout Checklist screen (`ActiveWorkoutChecklistScreen` + `ActiveWorkoutViewModel`) that lets users start today's scheduled workout, pick and execute items in any order, mark individual items finished or skipped, add ad-hoc exercises mid-session, enter session calories, and save the completed session.

## Tasks
- [ ] Implement `ActiveWorkoutViewModel` session lifecycle:
  - Starting a scheduled plan creates a `WorkoutSessionEntity` (`start_ts_utc`, `end_ts_utc = null`) and pre-populates `WorkoutSessionItemEntity` rows (`status = "pending"`, `planned_order = 1..N`) atomically in Room.
  - Selecting *any* item transitions it to `in_progress`, stamps `started_ts_utc` and the next sequential `execution_order`, and navigates to the Strength or Cardio execution screen.
  - Marking an item Finished sets `status = "completed"` + `completed_ts_utc`; skipping sets `status = "skipped"`; **+ Add Exercise** inserts an ad-hoc `WorkoutSessionItemEntity` (`plan_item_client_uuid = null`).
  - Finishing the workout stamps `end_ts_utc`, `active_duration_sec`, `calories_burned`/`calories_source`, and HR rollups, then triggers foreground sync.
- [ ] Build `ActiveWorkoutChecklistScreen`:
  - Top bar with live pulsing watch BPM pill and back navigation (without terminating the active session).
  - Progress card showing plan `goal`, start time, live tabular elapsed timer, progress bar (`X/Y done`), and remaining count.
  - **Remaining** section (showing muscle/cardio tag, `purpose`, auto-progression badge if ready, **Start/Continue**, and **Skip**) and collapsible **Finished** section (emerald checkmarks + compact set/cardio summaries + tap-to-edit).
  - Session calories stepper/input and **`Finish Workout & Save Session`** CTA.
- [ ] Write JVM unit tests verifying non-linear `execution_order`, restart/process-death state restoration from Room, skip/ad-hoc item handling, and session completion rollups.

## Acceptance Criteria
- Users can execute exercises in any order (e.g., `#3` before `#2`), mark each item finished, see the live remaining count drop, kill/reopen the app with zero lost progress, and save the finished session offline.

## Evidence & Artifacts
- [`artifacts/story-13.1-13.3-verification.log`](./artifacts/story-13.1-13.3-verification.log) (`ktlintCheck`, `detekt`, `testDebugUnitTest` 193/193, `lintDebug`, `assembleDebug`)
