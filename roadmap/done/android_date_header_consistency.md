# Roadmap: Android App — Date Header, Vital Detail Date Switching & Vitals Grid Consistency

**Status:** Done (Epic 7 — [Story 7.1](../../android_app/epics/done/epic-07-ui-polish-watch-controls-battery/story-7.1-date-header-detail-date-switching-and-vitals-grid.md))  
**Target Area:** `android_app/` (`TodayScreen`, `LogsScreen`, `DailyNotesContent`, `MetricDetailScreen`, shared UI components)

---

## Problem Statement

Several layout and navigation inconsistencies exist across `Today`, `Logs`, and the `MetricDetail` (vitals) views in `android_app/`:

1. **Date Header Scrolls Away (`Today` & `Logs`):**
   - In [`TodayScreen.kt`](../../android_app/app/src/main/java/com/watchcompanion/app/ui/today/TodayScreen.kt), `DateStepper` is placed as an `item` inside `LazyColumn`, so scrolling down the dashboard scrolls the active date out of view.
   - In [`LogsScreen.kt`](../../android_app/app/src/main/java/com/watchcompanion/app/ui/logs/LogsScreen.kt), the top `SingleChoiceSegmentedButtonRow` (`Daily Notes` / `Body`) stays pinned at the top, while `DateStepperBar` in [`DailyNotesContent.kt`](../../android_app/app/src/main/java/com/watchcompanion/app/ui/logs/DailyNotesContent.kt) is placed as an `item` inside `LazyColumn` and scrolls out of view.

2. **Inconsistent Date Bar Styling & Interaction:**
   - `TodayScreen`'s `DateStepper` renders a plain `TextButton` (`"Today, MMM d"` / `"MMM d"`), jumps to today when tapped (no calendar picker), and disables the next-day arrow on Today.
   - `DailyNotesContent`'s `DateStepperBar` renders a bordered pill `Surface` with a `CalendarToday` icon (`"Today · MMM d"` / `"Yesterday · MMM d"` / `"EEE, MMM d"`), opens a date picker dialog when tapped, and allows stepping forward.

3. **No Date Switching Inside Vital / Metric Detail Views (`MetricDetailScreen`):**
   - In [`MetricDetailScreen.kt`](../../android_app/app/src/main/java/com/watchcompanion/app/ui/detail/MetricDetailScreen.kt), `uiState.endDate` is displayed as static subtitle text (`"${uiState.endDate} · ${uiState.range.label}"`) with no way to change the date.
   - Users must navigate back to `TodayScreen`, change the date there, and re-enter the vital (e.g., Heart Rate, SpO2, Steps, Sleep, Energy, Stress/HRV, Body Weight) to inspect a different day or end-date window.

4. **Inconsistent Card Sizing in the Today Vitals 2×2 Grid:**
   - In [`TodayScreen.kt`](../../android_app/app/src/main/java/com/watchcompanion/app/ui/today/TodayScreen.kt), the 4 vitals cards (**Resting HR**, **Steps**, **SpO2**, **HRV / Stress**) are arranged in two separate `Row`s without equal-height constraints.
   - Because **Steps** (`% of goal`) and **HRV / Stress** (`Stress · <zone>`) render a footnote line while **Resting HR** and **SpO2** do not (and empty states can also vary), the 4 cards end up with uneven heights across the 2×2 grid.

---

## Proposed Solution

1. **Pin the Date Header Above the Scroll Container (`Today` & `Logs`):**
   - **Today view:** Move the date stepper out of `LazyColumn` so it remains fixed at the top of the screen above `PullToRefreshBox` / `LazyColumn` (matching the pinned top bar pattern in `LogsScreen`).
   - **Logs view (`Daily Notes` sub-tab):** Keep the `SingleChoiceSegmentedButtonRow` pinned at the top and pin the date stepper directly underneath it (outside `LazyColumn`), so the selected date always remains visible while scrolling.

2. **Unify Into One Shared Date Header Component:**
   - Extract a reusable `WatchDateHeader` (or `DateStepperBar`) composable into `ui/components/` used by `TodayScreen`, `DailyNotesContent`, and `MetricDetailScreen`.
   - Standardize the visual presentation (pill/chip styling, calendar icon, tabular numerals, consistent label format such as `"Today · MMM d"` / `"Yesterday · MMM d"` / `"EEE, MMM d"`).
   - Standardize interactions:
     - Left/Right chevrons step by `-1` / `+1` day (or by the active range window in `MetricDetailScreen`, with forward stepping disabled past today where applicable).
     - Tapping the center date pill opens a calendar date picker (with a quick **"Today"** action so jumping back to Today is fast).

3. **Enable Date Switching Inside `MetricDetailScreen`:**
   - Wire `MetricDetailViewModel` to accept date changes (`onStepDate` / `onSelectDate`) updating `endDate` and reloading the active `MetricType` + `DetailRange` (`1D`, `7D`, `30D`, `90D`, `1Y`), clearing any active chart scrub readout on change.
   - Surface the shared pinned date header in `MetricDetailScreen` so users can browse days/periods directly inside Heart Rate, SpO2, Steps, HRV/Stress, Sleep, Energy, and Body Weight without returning to `TodayScreen`.

4. **Enforce Uniform Width & Height on the Today Vitals 2×2 Grid:**
   - Give all 4 cards (**Resting HR**, **Steps**, **SpO2**, **HRV / Stress**) equal width (`Modifier.weight(1f)`) and consistent height (e.g., `Modifier.height(IntrinsicSize.Max)` on each `Row` combined with `fillMaxHeight()` on cards, plus a shared fixed/minimum card height such as `minHeight` or uniform footnote/spacer reservation across all 4 cards) so all 4 tiles match in size regardless of whether a footnote or empty state is shown.

---

## Acceptance Criteria

- [ ] Scrolling down in **Today** keeps the date header pinned at the top of the screen.
- [ ] Scrolling down in **Logs → Daily Notes** keeps both the `Daily Notes | Body` segmented toggle and the date header pinned at the top of the screen.
- [ ] **Today**, **Logs**, and **MetricDetail** use the same shared date header composable with identical layout, typography, and date-picker/stepper behavior.
- [ ] Inside any **Vital / Metric Detail** view (`MetricDetailScreen`), users can step dates backward/forward or pick a date from the calendar without backing out to Today.
- [ ] All 4 cards in the **Today → Vitals** 2×2 grid (**Resting HR**, **Steps**, **SpO2**, **HRV / Stress**) have identical width and height in both populated and empty states.
- [ ] Pull-to-refresh continues to work smoothly on Today and Logs without clipping or overlapping pinned headers.
- [ ] Existing Compose UI tests, ViewModel unit tests, and `ktlint` pass.
