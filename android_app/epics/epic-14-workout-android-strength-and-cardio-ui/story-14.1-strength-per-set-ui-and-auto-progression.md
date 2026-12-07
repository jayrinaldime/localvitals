# Story 14.1: Strength Execution UI (Independent Per-Set Weight/Reps/Timed Holds, `form_cues`, Auto-Progression & YouTube Demo)

**Epic:** [Epic 14 — Android Strength Per-Set UI & Cardio `0x77`/`0x78` Live HR UI](./README.md)  
**Status:** `Completed`

## Scope
Build `StrengthExecutionScreen` and `StrengthExecutionViewModel` for logging weightlifting, machine, dumbbell, and timed isometric exercises with independent per-set controls and beginner-friendly guidance.

## Tasks
- [x] Implement pure-Kotlin `StrengthProgressionHelper`:
  - Loads previous completed session sets for the same `exercise_client_uuid` to format inline **`Last time`** text (e.g., `60 kg · 5 / 4 / 3 reps`).
  - Computes **double-progression hint** (e.g., `"Hit 3×12 last time → try +2.5 kg today"`) when all previous working sets met `target_reps_max`.
  - Computes live session volume (`weight_kg × (2 if per_hand else 1) × reps`) and converts display weights using `users.unit_system` (`kg`/`lb`).
- [x] Build `StrengthExecutionScreen`:
  - Header card with `muscle_group` + `target_muscle` tags, machine name, `machine_notes` (seat/pin), live volume (`tnum`), compact inline **1–2 line `form_cues`** card, **`Last time`** + progression hint pill, and **`▶ Watch Form Demo`** button (when `demo_video_url` is a valid `https://` URL, launching Android `Intent.ACTION_VIEW` externally without stopping the active workout).
  - Independent per-set rows (`#1`, `#2`, `#3`…): tappable `set_type` (`working` | `warmup` | `drop` | `failure`), independent weight stepper/input (labeled `kg/hand` or `lb/hand` when `weight_basis = per_hand`), independent reps stepper/input (or `duration_sec` mm:ss input for timed isometric exercises like Planks/Dead Hangs), optional RPE/note toggle, and per-set `✓` done button (`completed_ts_utc`).
  - **`+ Add Set`** button (pre-filling from previous set), **`Mark Exercise Finished ✓`** CTA returning to `ActiveWorkoutChecklistScreen`.
- [x] Write JVM unit tests for `StrengthProgressionHelper`, variable per-set edits (`5/4/3`), timed isometric sets, `per_hand` volume math, and `https://` URL validation.

## Acceptance Criteria
- Every set row edits weight and reps independently and persists immediately to Room (`PENDING_PUSH`).
- Tapping `▶ Watch Form Demo` opens YouTube externally and returning to the app preserves all sets and timers.

## Evidence & Artifacts
- [`epic-14-gradle-gate.txt`](./artifacts/epic-14-gradle-gate.txt) — Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest` 204/204 passing, `lintDebug`, `assembleDebug`).
