# Story 28.5: Android `Today` &amp; `MetricDetailScreen` High-Res Helio Charts

**Status:** `[ ]` Todo  
**Scope:** `android_app/` (`TodayViewModel.kt`, `TodayScreen.kt`, `MetricDetailViewModel.kt`, `MetricDetailScreen.kt`, `MetricChartBuilder.kt`, `DaySummaryBuilder.kt`)

## Goal
Connect `Today` and `MetricDetailScreen` to the Room `v8` Helio Strap DAOs so users can inspect 1-minute heart rate, skin temperature (with baseline delta), overnight respiratory rate, and BioCharge / PAI / overnight HRV &amp; OSA offline on Android—while keeping `HK13_XXXX`-only dates rendering cleanly without empty clutter.

## Implementation Tasks
1. **Adaptive 1-Min / 5-Min HR (`DaySummaryBuilder.kt`, `MetricChartBuilder.kt`):**
   - Observe `HeartRate1mDao` alongside `HeartRate5mDao`; when 1-min rows exist for the selected date, render 1-min HR with min/max range shading and scrub readout, falling back seamlessly to 5-min HR on `HK13_XXXX` days.
2. **Conditional Helio Metric Cards on `TodayScreen` (`TodayViewModel.kt`, `TodayScreen.kt`):**
   - Observe `SkinTemperature1mDao`, `SleepRespiratoryRateDao`, and `DailyReadinessDao`.
   - When non-empty for the active profile/date, display compact cards/chips for **Skin Temp (°C + delta)**, **Resp Rate (br/min)**, and **BioCharge / PAI / OSA Score** (automatically hidden on `HK13`-only profiles).
3. **Interactive Detail Views (`MetricDetailViewModel.kt`, `MetricDetailScreen.kt`):**
   - Add `MetricType.SKIN_TEMP` and `MetricType.RESPIRATORY_RATE` (plus Readiness/BioCharge summary stats) with `1D / 7D / 30D` range chips and finger-drag scrub readouts matching existing Vico/Compose Canvas styling in Dark &amp; Light themes.

## Automated Unit Test &amp; Lint Criteria
- Unit tests for `DaySummaryBuilder` and `MetricChartBuilder` covering 1-min HR preference, 5-min fallback on `HK13`-only dates, Skin Temp delta formatting, and conditional visibility when Helio DAOs are empty.
- `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Evidence &amp; Artifacts
- *(To be populated in `epics/epic-28-helio-strap-android-wiring-and-decoder-fixes/artifacts/`.)*
