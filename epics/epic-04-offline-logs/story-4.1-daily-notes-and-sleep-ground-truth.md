# Story 4.1: Daily Notes & Sleep Ground-Truth Offline Editor

**Epic:** [Epic 4 — Offline-First Logs (Daily Notes & Body Tracking)](./README.md)  
**Status:** `Todo`

## Scope
Implement the `Logs` tab segmented container (`Daily Notes` | `Body`) and the `Daily Notes` offline-first editor (`ui_design.md` Section 5.3A) supporting date stepping, bedtime/wake ground-truth time pickers, sleep quality `1–5`, nap windows, preset & custom tags, free-form notes, soft-delete, and draft protection during in-flight sync pulls.

## Tasks
- [ ] Build `LogsScreen` host with Material 3 `SingleChoiceSegmentedButtonRow` (`Daily Notes` | `Body`) and `PullToRefreshBox` triggering `SyncCoordinator.syncNow()`.
- [ ] Build `DailyNotesViewModel` & `DailyNotesContent`:
  - Date stepper (`‹ Today, Dec 5 ›`) + DatePicker dialog for jumping to any date.
  - **Sleep Ground-Truth Card:**
    - Bedtime (`actual_sleep_start`) & Wake Time (`actual_sleep_end`) inputs using Material 3 `TimePicker` (supporting partial overrides — entering only start or only end — matching `D-014`).
    - Clear button for sleep timestamps.
    - Sleep Quality `1–5` selector chips.
    - `Had a Nap?` toggle revealing dynamic nap window rows (`nap_windows_json`).
  - **Tags & Notes Card:**
    - Preset tag `FilterChip` group (`workout`, `caffeine`, `travel`, `alcohol`, `sick`) + `+ custom` tag input dialog (`tags_json`).
    - Multi-line free-form notes field (`notes`).
    - Inline sync status indicator (`● Saved locally · Synced ✓` vs `● Saved locally · Pending push`) and `Save Note` / `Delete Note` actions.
- [ ] Implement draft protection so concurrent Room updates from a sync pull never clobber an actively edited unsaved form.
- [ ] Write to Room immediately with `syncState = "PENDING_PUSH"`, `updatedUtc = clock.nowEpochSeconds()`, and trigger a non-blocking foreground `SyncCoordinator.triggerForegroundSync()` when online; deleting sets `deletedUtc`.
- [ ] Add `DailyNotesViewModel` unit tests and Robolectric Compose UI tests (form validation, offline save sets `PENDING_PUSH`, partial sleep override persistence, draft protection).

## Acceptance Criteria
- Saving or deleting a Daily Note works 100% offline with zero network calls and increments the top status pill's pending counter.
- All unit and Compose UI tests pass.

## Evidence & Artifacts
- *(Add ViewModel & Compose UI test logs in `epics/epic-04-offline-logs/artifacts/` upon completion.)*
