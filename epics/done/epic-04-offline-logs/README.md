# Epic 4: Offline-First Logs (Daily Notes & Body Tracking)

**Status:** `Completed`

## Goal
Deliver the complete `Logs` tab (`Daily Notes` | `Body` Material 3 segmented toggle) supporting 100% offline-first CRUD for daily context notes, sleep ground-truth timestamps/quality/naps, and unit-aware (`metric`/`imperial`) dated body weight & height logs with instant optimistic Room writes, soft-delete tombstones, and sync status indicators.

## Storyboard — `Logs` Tab Offline Workflow

```mermaid
flowchart LR
    T["Logs Tab<br/>[ Daily Notes | Body ]"] -->|"Daily Notes"| N["Date Stepper (‹ Today ›)<br/>Bedtime & Wake TimePicker · Quality 1–5 · Naps<br/>Preset + Custom Tags · Notes · Save"]
    T -->|"Body"| B["Weight KPI + WHO BMI + 30d Delta<br/>30-Day Trend Sparkline<br/>[+ Log Weight] [+ Height]<br/>Recent Entries (● Pending / ✓ Synced)"]
    N -->|"Instant Write"| R[("Room DB (PENDING_PUSH)<br/>+ Foreground Sync if Online")]
    B -->|"Instant Write / Soft Delete"| R
```

- **Instant Optimistic UI:** Every save or delete updates Room first and reflects immediately via `Flow<T>`—never waiting for the network.
- **Draft Protection:** Background sync pulls refresh the screen smoothly without overwriting active unsaved form edits.
- **Pull-to-Refresh:** Swiping down on `Logs` triggers `SyncCoordinator.syncNow()`.

## Stories

| Story | Title | Status |
| --- | --- | --- |
| [Story 4.1](./story-4.1-daily-notes-and-sleep-ground-truth.md) | Daily Notes & Sleep Ground-Truth Offline Editor | `[x]` Completed |
| [Story 4.2](./story-4.2-body-weight-height-tracker.md) | Body Weight & Height Tracker (Unit-Aware & Offline CRUD) | `[x]` Completed |

## Automated Unit Test Criteria (CI Regression Gate)

Run via `./gradlew testDebugUnitTest` (JUnit 5 + `kotlinx-coroutines-test` + Robolectric + `compose-ui-test-junit4`):
- [x] **Daily Notes Offline CRUD & Draft Protection:** ViewModel + Room tests verify offline save writes `PENDING_PUSH` with `updatedUtc`, partial sleep overrides (only bedtime or only wake time) persist accurately, soft-delete sets `deletedUtc`, and concurrent Room sync emissions do not overwrite unsaved form drafts.
- [x] **Body Metrics Math & Unit Conversions:** Pure JUnit 5 tests verify exact `kg ↔ lb` and `cm ↔ ft'in"` conversions, WHO BMI boundary categories (`Underweight`/`Normal`/`Overweight`/`Obese`), 30-day delta, and 7-day rolling averages on sparse datasets.
- [x] **Body Logs Offline CRUD:** ViewModel + Room tests verify `UUID` `clientUuid` generation on create, canonical metric DB storage regardless of `unit_system`, soft-delete tombstones, and `UserProfileEntity.heightCm` sync on height save.
- [x] **Logs Compose UI Tests:** Robolectric Compose tests verify empty states (no fake `0.0 kg` / `BMI 0`), validation errors on invalid inputs, pending vs. synced entry badges, and date stepper navigation.

## User Acceptance Criteria (On-Device APK Testing)

Install the Epic 4 APK on your Android 15–17 phone and verify both offline CRUD and bidirectional server sync:
- [ ] **100% Offline Daily Note CRUD:** Turn on **Airplane Mode** → open `Logs → Daily Notes` → set Bedtime & Wake time, pick Sleep Quality (`1–5`), toggle a nap, select preset + custom tags, write a note, and tap `Save Note` → confirm instant save, amber `● Offline · 1 pending` top pill, and full persistence after force-closing & relaunching offline.
- [ ] **100% Offline Body Weight & Height CRUD:** Still in **Airplane Mode** → switch to `Logs → Body` → log a weight (with optional body fat %) and a height entry → confirm BMI + WHO category + 30-day sparkline update immediately, edit an entry, and delete a test entry.
- [ ] **Unit Conversion Accuracy:** Switch your profile between `Metric` and `Imperial` in `Settings` → return to `Logs → Body` → confirm `kg`/`lb` and `cm`/`ft'in"` display and input accurately without corrupting stored values.
- [ ] **Reconnect Bidirectional Sync:** Turn off **Airplane Mode** → confirm pending changes push automatically (`● Synced ✓`) and verify the exact notes, weight, and height entries appear in `web_dashboard` (`/notes` and `/body`).
- [ ] **Concurrent Edit Merge (Conflict Safety):** Turn on Airplane Mode → edit today's **tags/notes** on the phone while editing today's **sleep bedtime/wake time** on `web_dashboard` → reconnect the phone and sync → confirm **both** edits are preserved on both phone and `web_dashboard` with zero data loss.

## Out of Scope
- Gym workouts, Diet/Calories, Blood Pressure, and Body Circumferences (post-MVP Phases 2–4, designed to plug into `Logs` later).
