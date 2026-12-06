# Story 7.4: Watch Battery History Detail View (`MetricType.BATTERY`)

**Epic:** [Epic 7 — UI Consistency, Always-Available Watch Controls & Battery Insights](./README.md)  
**Roadmap Spec:** [`roadmap/done/android_battery_history_detail.md`](../../../../roadmap/done/android_battery_history_detail.md)  
**Status:** `Completed`

## Scope
Make the battery indicator on `WatchScreen` tappable to open `MetricDetailScreen` for `MetricType.BATTERY`, querying historical `BatteryReadingEntity` rows from Room and rendering an interactive `0–100%` time-series chart (`1D` / `7D` / `30D`) with charging state annotations, touch scrubbing, and summary stats.

## Implementation Plan & Tasks

1. **Add Battery Range Query to `DashboardDao.kt`:**
   - Add `observeBatteryReadings(deviceMac: String, startTsUtc: Long, endTsUtc: Long): Flow<List<BatteryReadingEntity>>` ordered by `recorded_ts_utc ASC`.

2. **Extend `MetricChartBuilder.kt` & `MetricCharts.kt` for `MetricType.BATTERY`:**
   - Add `MetricType.BATTERY` (`ranges = listOf(DetailRange.D1, DetailRange.D7, DetailRange.D30)`), `PanelTitle.BATTERY`, and battery `StatKey` entries (`CURRENT`, `LOWEST`, `PEAK`, `LAST_CHARGED` or reusing `StatKey.CURRENT`, `StatKey.LOWEST`, `StatKey.PEAK` + new `StatKey.LAST_CHARGED`).
   - Map `BatteryReadingEntity` samples into a `0–100%` time-series chart across `1D`, `7D`, and `30D`, visually distinguishing/annotating charging samples (`isCharging == true`).
   - Format touch-scrub readout with exact timestamp, battery percentage (`%`), and charging status (`Charging` / `Discharging`).
   - Optionally render the user's configured low-battery threshold (`AppPreferences.lowBatteryThresholdPct`) as a dashed reference line.

3. **Wire `MetricDetailViewModel.kt`, `MetricDetailScreen.kt` & `WatchNavHost.kt`:**
   - Resolve the active user's primary paired watch `deviceMac` in `MetricDetailViewModel` when `metric == MetricType.BATTERY`, compute `[startTsUtc, endTsUtc]` for the selected `endDate` and `DetailRange`, and observe `observeBatteryReadings`.
   - Render empty-state handling cleanly when no battery history exists for the selected range.
   - Add string resources in `app/src/main/res/values/strings.xml` (`AD-007`).

4. **Make Battery Indicator Tappable on `WatchScreen.kt`:**
   - Make the battery pill/indicator in `WatchHeaderRow` clickable (`>= 48dp` touch target + subtle interactive affordance) and wire `onOpenBatteryHistory: () -> Unit` in `WatchScreen` → `WatchNavHost.kt` to navigate to `WatchRoute.MetricDetail(MetricType.BATTERY.name, todayDate)`.

5. **Tests & Verification:**
   - Add `DashboardDaoTest` coverage for `observeBatteryReadings`, `MetricChartBuilderTest` coverage for battery series, charging annotations, and empty range, and Compose UI tests for tapping the battery indicator and rendering `MetricDetailScreen` for `MetricType.BATTERY`.
   - Run `./gradlew ktlintFormat` and `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- [x] Tapping the battery indicator on `WatchScreen` opens `MetricDetailScreen` for `MetricType.BATTERY`.
- [x] The battery detail view displays battery level (`0–100%`) over time across `1D`, `7D`, and `30D` ranges with interactive touch scrubbing.
- [x] Charging periods/samples (`isCharging == true`) are clearly indicated in the chart/readout and summary stats.
- [x] Empty-state handling is shown cleanly if no battery history exists for the selected range.
- [x] Unit tests cover `DashboardDao` / `MetricChartBuilder` battery series mapping, and `ktlint` passes.

## Evidence & Artifacts
- [`story-7.4-verification.txt`](./artifacts/story-7.4-verification.txt) — `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` (`BUILD SUCCESSFUL` with JDK 21)
