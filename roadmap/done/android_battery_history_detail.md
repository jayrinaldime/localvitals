# Roadmap: Android App — Watch Battery History Detail View

**Status:** Planned  
**Target Area:** `android_app/` (`WatchScreen`, `MetricDetailScreen`, `MetricDetailViewModel`, `MetricChartBuilder`, `DashboardDao`, `WatchNavHost`)

---

## Problem Statement

Currently, [`WatchScreen.kt`](../android_app/app/src/main/java/com/watchcompanion/app/ui/watch/WatchScreen.kt) displays only the latest battery percentage and charging icon inside `WatchHeaderRow`, and tapping it does nothing. Although Room already stores historical `BatteryReadingEntity` rows in `battery_readings` (`recorded_ts_utc`, `level_pct`, `is_charging`), [`DashboardDao.kt`](../android_app/app/src/main/java/com/watchcompanion/app/data/local/dao/DashboardDao.kt) only exposes `observeLatestBattery(deviceMac)` and `MetricType` in [`MetricChartBuilder.kt`](../android_app/app/src/main/java/com/watchcompanion/app/ui/detail/MetricChartBuilder.kt) does not include `BATTERY`.

Users have no way to inspect watch battery drain or charging history over time inside the Android app.

---

## Proposed Solution

1. **Make the Watch Battery Indicator Tappable (`WatchScreen.kt`):**
   - Make the battery pill/indicator in `WatchHeaderRow` clickable (with clear tap target sizing and subtle interactive affordance) to navigate to `MetricDetailScreen` with `MetricType.BATTERY`.

2. **Add `MetricType.BATTERY` to the Vitals / Metric Detail Flow:**
   - Extend `MetricType` in [`MetricChartBuilder.kt`](../android_app/app/src/main/java/com/watchcompanion/app/ui/detail/MetricChartBuilder.kt) with `BATTERY` supporting `1D`, `7D`, and `30D` (`DetailRange.D1`, `D7`, `D30`).
   - Add a time-range query in [`DashboardDao.kt`](../android_app/app/src/main/java/com/watchcompanion/app/data/local/dao/DashboardDao.kt) (e.g., `observeBatteryReadings(deviceMac, startTsUtc, endTsUtc)`) returning chronological `BatteryReadingEntity` samples.
   - Wire `MetricDetailViewModel` and `MetricDetailScreen` to load and render battery history with the same interactive touch-scrubbing chart experience used by the vitals views.

3. **Battery Chart & Summary Details:**
   - **Time-series chart (`0–100%`):** Plot battery percentage over time (`1D`, `7D`, `30D`), visually distinguishing or annotating charging samples (`isCharging == true`).
   - **Touch scrub readout:** Show exact timestamp, battery percentage (`%`), and charging status (`Charging` / `Discharging`) when scrubbing.
   - **Summary cards / stats:** Surface key context such as current level & charging state, period Min / Max, and last charged timestamp (and optionally indicate the user's low-battery threshold line once [`android_low_battery_notifications.md`](./android_low_battery_notifications.md) is implemented).

---

## Acceptance Criteria

- [ ] Tapping the battery indicator on `WatchScreen` opens `MetricDetailScreen` for `MetricType.BATTERY`.
- [ ] The battery detail view displays battery level (`0–100%`) over time across `1D`, `7D`, and `30D` ranges with interactive touch scrubbing.
- [ ] Charging periods/samples (`isCharging == true`) are clearly indicated in the chart/readout and summary stats.
- [ ] Empty-state handling is shown cleanly if no battery history exists for the selected range.
- [ ] Unit tests cover `DashboardDao` / `MetricChartBuilder` battery series mapping, and `ktlint` passes.
