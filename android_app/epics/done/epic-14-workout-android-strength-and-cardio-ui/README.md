# Epic 14: Android Strength Per-Set UI & Cardio `0x77`/`0x78` Live HR UI

**Status:** `Completed`

## Goal
Deliver both workout-type-specific gym-floor execution UIs on Android: the **Strength / Weightlifting Per-Set UI** (independent variable reps/weights like `5 / 4 / 3`, timed isometric holds, inline `form_cues`, `Last time` + double-progression hint, `▶ Watch Form Demo` YouTube intent, and per-exercise rest timer) and the **Cardio / Treadmill Live HR UI** backed by a `connectedDevice` Foreground Service streaming `HK13_XXXX` `0x77`/`0x78` telemetry with Tanaka HR zones, target zone drift alerts, and Watch/Treadmill/Manual calorie logging.

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 14.1](./story-14.1-strength-per-set-ui-and-auto-progression.md) | Strength Execution UI (Independent Per-Set Weight/Reps/Timed Holds, `form_cues`, Auto-Progression & YouTube Demo) | `[x]` Completed |
| [Story 14.2](./story-14.2-rest-timer-and-foreground-ble-workout-service.md) | Per-Exercise Rest Timer & Foreground BLE Workout Service (`0x77`/`0x78`, 5s HR Cadence, Reconnect & Handoff Priority) | `[x]` Completed |
| [Story 14.3](./story-14.3-cardio-treadmill-live-hr-zone-drift-and-calories.md) | Cardio / Treadmill Live HR UI (Tanaka HR Zones, Rolling Sparkline, Target Zone Drift Alerts & Calories) | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)
- [x] `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` passes.
- [x] JVM unit tests verify independent per-set editing (`5/4/3` reps, timed `duration_sec` sets, `weight_basis = per_hand` volume `×2`), double-progression hint logic, `https://`-only YouTube intent guard, 5s HR sample downsampling, Tanaka HR zone thresholds, 30s zone-drift debounce, and `0x77 [4, sportType]` guaranteed cleanup via `FakeWatchSimulator`.

## User Acceptance Criteria (On-Device APK Testing)
- [ ] On Strength UI, logging Set 1 (`60 kg × 5`), Set 2 (`60 kg × 4`), Set 3 (`60 kg × 3`) triggers the per-exercise rest timer, tapping `▶ Watch Form Demo` opens YouTube without stopping the workout timer or live HR, and tapping `Mark Exercise Finished ✓` returns to the checklist with the updated remaining count.
- [ ] On Cardio / Treadmill UI with `HK13_XXXX`, live BPM, HR Zone, rolling waveform, steps, and watch kcal update continuously even with the phone screen locked, zone drift nudges trigger when out of zone >30s, treadmill console calories can override watch kcal, and finishing cleanly stops watch PPG (`0x77 [4, sportType]`) and syncs to the server.
