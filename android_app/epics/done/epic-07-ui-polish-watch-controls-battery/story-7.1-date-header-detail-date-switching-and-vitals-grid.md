# Story 7.1: Date Header Consistency, Detail Date Switching & Uniform Vitals Grid

**Epic:** [Epic 7 — UI Consistency, Always-Available Watch Controls & Battery Insights](./README.md)  
**Roadmap Spec:** [`roadmap/done/android_date_header_consistency.md`](../../../../roadmap/done/android_date_header_consistency.md)  
**Status:** `Completed`

## Scope
Pin and unify the date header across `TodayScreen`, `LogsScreen` (`DailyNotesContent`), and `MetricDetailScreen`, enable date stepping and calendar date picking directly inside `MetricDetailScreen`, and enforce uniform width and height across the 4 cards in the **Today → Vitals** 2×2 grid.

## Implementation Plan & Tasks

1. **Extract Shared `WatchDateHeader` Composable:**
   - Create `android_app/app/src/main/java/com/watchcompanion/app/ui/components/WatchDateHeader.kt`.
   - Standardize styling based on `DailyNotesContent`'s pill `Surface` with `CalendarToday` icon, `tabularNumerals()`, and consistent label formatting (`"Today · MMM d"`, `"Yesterday · MMM d"`, `"EEE, MMM d"`).
   - Support `-1` / `+1` day chevrons, `allowFutureDates: Boolean` (disabling forward arrow when `selectedDate >= todayDate` if `false`), and tapping the center pill to open a Material 3 `DatePickerDialog` with a quick **"Today"** action button.
   - Add string resources in `app/src/main/res/values/strings.xml` (`AD-007`).

2. **Pin Date Header in `TodayScreen` & Wire Date Picker (`TodayViewModel`):**
   - In `TodayViewModel.kt`: expose `todayDate: LocalDate` in `TodayUiState` and add `selectDate(date: LocalDate)` (clamping `date <= today()`).
   - In `TodayScreen.kt`: add `onSelectDate: (LocalDate) -> Unit = {}` to `TodayActions`; move the date header out of `LazyColumn` into a parent `Column` above `PullToRefreshBox` so it stays pinned while scrolling.
   - Wire `onSelectDate = todayViewModel::selectDate` in `WatchNavHost.kt`.

3. **Pin Date Header in `LogsScreen` (`Daily Notes` Sub-Tab):**
   - In `LogsScreen.kt`: when `activeSubTab == LogsSubTab.DAILY_NOTES`, render `WatchDateHeader` pinned directly beneath `SingleChoiceSegmentedButtonRow` (above `PullToRefreshBox` / `LazyColumn`).
   - In `DailyNotesContent.kt`: remove the scrolling `DateStepperBar` `item` from `LazyColumn` (and clean up any unused private helpers/imports) while keeping `DailyNotesModalDialogs` or delegating the date picker cleanly to `WatchDateHeader`.

4. **Enable Date Switching Inside `MetricDetailScreen`:**
   - In `MetricDetailViewModel.kt`: expose `todayDate: LocalDate` in `MetricDetailUiState` and add `selectDate(date: LocalDate)` (clamped to `<= today()`, alongside existing `stepDate(deltaDays: Long)`).
   - In `MetricDetailScreen.kt`: replace the static `uiState.endDate.toString() + " · " + uiState.range.label` subtitle with a pinned `WatchDateHeader` (passing `allowFutureDates = false`), and reset `scrub = null` whenever the date changes.
   - In `WatchNavHost.kt` (`MetricDetailDestination`): pass `onStepDate = vm::stepDate` and `onSelectDate = vm::selectDate`.

5. **Enforce Uniform Width & Height on Today Vitals 2×2 Grid:**
   - In `TodayScreen.kt`: wrap each 2-card `Row` with `Modifier.fillMaxWidth().height(IntrinsicSize.Max)`, apply `Modifier.weight(1f).fillMaxHeight()` to all 4 cards (`Resting HR`, `Steps`, `SpO2`, `HRV / Stress`), and reserve a consistent minimum card height / footnote slot so populated and empty cards match identically.

6. **Tests & Verification:**
   - Update/add unit and Compose UI tests in `TodayViewModelTest`, `MetricDetailViewModelTest`, `TodayScreenUiTest`, `LogsScreenUiTest`, and `MetricDetailScreenUiTest`.
   - Run `./gradlew ktlintFormat` and `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- [x] Scrolling down in **Today** keeps the date header pinned at the top of the screen.
- [x] Scrolling down in **Logs → Daily Notes** keeps both the `Daily Notes | Body` segmented toggle and the date header pinned at the top of the screen.
- [x] **Today**, **Logs**, and **MetricDetail** use the same shared `WatchDateHeader` composable with identical layout, typography, and date-picker/stepper behavior.
- [x] Inside any **Vital / Metric Detail** view (`MetricDetailScreen`), users can step dates backward/forward or pick a date from the calendar without backing out to Today.
- [x] All 4 cards in the **Today → Vitals** 2×2 grid (**Resting HR**, **Steps**, **SpO2**, **HRV / Stress**) have identical width and height in both populated and empty states.
- [x] Pull-to-refresh continues to work smoothly on Today and Logs without clipping or overlapping pinned headers.
- [x] Existing Compose UI tests, ViewModel unit tests, and `ktlint` pass.

## Evidence & Artifacts
- [`story-7.1-verification.txt`](./artifacts/story-7.1-verification.txt) — `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` (`BUILD SUCCESSFUL` with JDK 21)
