# Epic 13: Android `Workout` Tab, Weekly Split Schedule & Active Session Checklist

**Status:** `Todo`

## Goal
Add **Workout** as a 5th destination in the floating bottom navigation pill, implement the pre-planned Weekly Split Schedule (`Push` / `Pull` / `Cardio` / `Rest` + calendar date overrides) with Plan Goal/Why cards and recovery-aware Readiness Nudge, build offline Exercise & Plan authoring (with starter ~25–30 beginner catalog), and implement the non-linear Active Scheduled Workout Checklist.

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 13.1](./story-13.1-workout-tab-schedule-and-readiness-nudge.md) | 5th `Workout` Nav Tab, Weekly Split Schedule, Goal/Why Card & Readiness Nudge | `[ ]` Todo |
| [Story 13.2](./story-13.2-manage-exercises-and-workout-plans-offline.md) | Offline Exercise Catalog (Beginner Seed + Custom CRUD) & Workout Plan Builder | `[ ]` Todo |
| [Story 13.3](./story-13.3-active-workout-checklist-and-session-lifecycle.md) | Active Scheduled Workout Checklist (Non-Linear Execution, Remaining Counter & Session Save) | `[ ]` Todo |

## Automated Unit Test Criteria (CI Regression Gate)
- [ ] `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` passes with zero hardcoded user-visible strings (`AD-007`).
- [ ] JVM unit tests verify weekly schedule + `date_override` resolution, readiness nudge trigger thresholds (`RHR +2σ` or sleep `< 5h`), starter catalog idempotency, `https://` YouTube URL validation, non-linear `execution_order` assignment, and mid-session restart persistence.

## User Acceptance Criteria (On-Device APK Testing)
- [ ] Floating pill bottom nav cleanly displays all 5 tabs (`Today · Workout · Logs · Watch · Settings`) in Dark and Light modes without crowding.
- [ ] User can assign Push / Pull / Cardio / Rest to Mon–Sun, override a specific date, create a custom exercise with a YouTube URL, build a plan with Goal/Why, start today's scheduled workout, complete/skip items in any order, background/reopen the app without losing checklist progress, and finish/save the session offline.
