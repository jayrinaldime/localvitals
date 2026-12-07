# Story 14.3: Cardio / Treadmill Live HR UI (Tanaka HR Zones, Rolling Sparkline, Target Zone Drift Alerts & Calories)

**Epic:** [Epic 14 — Android Strength Per-Set UI & Cardio `0x77`/`0x78` Live HR UI](./README.md)  
**Status:** `Completed`

## Scope
Build `CardioExecutionScreen` and `CardioExecutionViewModel` for treadmill, cycling, elliptical, rowing, and walking sessions with real-time `0x78` biometrics, Tanaka HR zones, rolling live waveform, target zone drift alerts, and Watch/Treadmill/Manual calorie entry.

## Tasks
- [x] Implement pure-Kotlin `HrZoneCalculator` (Tanaka `maxHr = 208 − 0.7 × age` from `UserProfileEntity.birthYear`, fallback `190 bpm`; Zone 1 `<60%`, Zone 2 `60–70%`, Zone 3 `70–80%`, Zone 4 `80–90%`, Zone 5 `>=90%`) and `ZoneDriftMonitor` (triggers gentle phone vibration or watch haptic nudge when live HR stays outside `target_hr_zone` for `> 30s`, with cooldown to avoid spam).
- [x] Build `CardioExecutionScreen` (matching `WatchTheme.colors.*` and `tnum` numerals):
  - Hero Live HR card: large Rose `#FB7185` BPM readout, live HR Zone badge, elapsed timer, Compose `Canvas` rolling live HR sparkline, and summary tiles (**Avg / Max HR**, **Steps (`0x78`)**, **Distance**).
  - Toggleable **Target HR Zone Drift Alert** banner showing in-zone vs. drift state.
  - **Calories Burned Card:** pre-populated with watch-computed `0x78` kcal (`calories_source = "watch"`), with one-tap source toggle (`Watch` | `Treadmill / Machine` | `Manual` | `Estimated`) and stepper/direct input for treadmill console override, plus optional distance / speed / incline fields.
  - **Pause / Resume** (`0x77 [2/3, sportType]`) and **`Finish & Save ✓`** (`0x77 [4, sportType]`, updating `WorkoutSessionItemEntity` / `WorkoutSessionEntity` with `start_ts_utc`, `end_ts_utc`, HR rollups, and calories).
- [x] Write JVM unit tests for `HrZoneCalculator`, `ZoneDriftMonitor` (30s debounce + cooldown), and `CardioExecutionViewModel` calorie source override & session save.

## Acceptance Criteria
- Live BPM, HR Zone, rolling sparkline, steps, and watch kcal update smoothly during active cardio; treadmill console calories override cleanly and persist to Room + server sync.
- Missing BLE/HR never fabricates `0 bpm` — displays `—` / `Reconnecting…` honestly.

## Evidence & Artifacts
- [`epic-14-gradle-gate.txt`](./artifacts/epic-14-gradle-gate.txt) — Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest` 204/204 passing, `lintDebug`, `assembleDebug`).
