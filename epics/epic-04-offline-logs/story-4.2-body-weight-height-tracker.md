# Story 4.2: Body Weight & Height Tracker (Unit-Aware & Offline CRUD)

**Epic:** [Epic 4 — Offline-First Logs (Daily Notes & Body Tracking)](./README.md)  
**Status:** `Completed`

## Scope
Implement the `Logs → Body` offline-first weight & height tracker (`ui_design.md` Section 5.3B) storing canonical metric values (`weightKg`, `heightCm`) in Room with `clientUuid` + soft-delete tombstones, rendering unit-aware (`kg`/`lb`, `cm`/`ft'in"`) readouts, WHO BMI calculation, 30-day delta, 30-day trend sparkline, and add/edit/delete sheets.

## Tasks
- [x] Implement pure Kotlin `BodyMetricsCalculator` & `UnitFormatter` utilities under `domain/`:
  - Exact `kg ↔ lb` and `cm ↔ ft'in"` conversions (canonical metric stored in DB, matching `D-019`).
  - WHO BMI calculation (`weightKg / (heightM * heightM)`) and category (`Underweight`, `Normal`, `Overweight`, `Obese`).
  - 30-day weight delta and 7-day rolling weight average.
- [x] Build `BodyLogsViewModel` & `BodyLogsContent`:
  - **Summary Card:** Latest weight (tabular numerals `tnum`), BMI + WHO category, 30-day delta, 30-day weight trend sparkline (Compose `Canvas` / Vico), and `[ + Log Weight ]` + `[ + Height ]` action buttons.
  - **Empty State:** Calm prompt when no weight/height has been logged yet (never renders `0.0 kg` or `BMI 0`).
  - **Recent Entries List (`Weight` | `Height` filter chips):** Dated entries showing weight + optional body fat % (or height in `cm`/`ft'in"` when `Height` is selected), notes, and sync status badge (Amber dot `●` = `PENDING_PUSH`, Emerald check `✓` = `SYNCED`); tapping any entry opens the edit/delete sheet.
  - **Add/Edit/Delete Modal Bottom Sheets:**
    - Weight sheet: Date picker, unit-aware weight input, optional body fat % (`0–100`), optional notes; generates `UUID.randomUUID().toString()` on create.
    - Height sheet: Date picker, unit-aware height input (`cm` or `ft` + `in`), optional notes; updates `UserProfileEntity.heightCm` locally on save.
    - Delete action sets `deletedUtc = clock.nowEpochSeconds()` and `syncState = "PENDING_PUSH"`.
- [x] Write JUnit 5 unit tests for `BodyMetricsCalculator` / `UnitFormatter` (metric/imperial round-trips, BMI boundary values, 30-day delta with sparse entries) and `BodyLogsViewModel` CRUD tests.

## Acceptance Criteria
- Adding, editing, and deleting weight/height entries works 100% offline with zero integer ID collisions (`clientUuid`).
- Switching `unit_system` between `Metric` and `Imperial` updates all inputs, labels, and history rows accurately without mutating canonical metric DB values.

## Evidence & Artifacts
- [`story-4.2-body-calculator-tests.xml`](./artifacts/story-4.2-body-calculator-tests.xml) — `BodyMetricsCalculatorTest` JUnit 5 XML report (6/6 passing: `kg↔lb` & `cm↔ft'in"` conversions, WHO BMI boundaries, 30-day delta, 7-day rolling averages, `DailyNoteCodec` JSON round-trip).
- [`story-4.2-body-vm-tests.xml`](./artifacts/story-4.2-body-vm-tests.xml) — `BodyLogsViewModelTest` JUnit XML report (4/4 passing: UUID + canonical metric storage from Imperial, local `UserProfileEntity.heightCm` & BMI update, soft-delete tombstones, input validation).
- [`story-4.2-gradle-verification-gate.txt`](./artifacts/story-4.2-gradle-verification-gate.txt) — Full Gradle verification gate (`ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`, 65/65 passing).
