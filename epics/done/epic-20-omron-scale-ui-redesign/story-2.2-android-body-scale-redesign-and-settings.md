# Story 2.2: Android Body Tab Redesign, Scale Detail Sheet, Profile Units & Settings → Smart Scale

**Epic:** [Epic 2 — Omron Smart Scale UI Redesign, Independent Profile Units & Rating Badges](./README.md)  
**Scope:** `android_app/`  
**Status:** `Completed`

## Scope
Redesign the Android `Body` tab (`BodyLogsContent.kt`, `BodyScaleSheets.kt`, `BodyEntrySheets.kt`) and `SettingsScreen.kt`: unified top-level `1D | 30D | 90D | 1Y | All` range bar, merged `WeightSummaryCard`, upgraded 2-column `ScaleCompositionCard` with polarity-aware rating badges, single-page `ScaleDetailModalSheet` (composition donut, multi-line BMI/Visceral Fat gauges, segmental breakdown, ratios, and 3 stacked trend charts synchronized with the header date, plus `Slot` badge, editable `Notes`, `Save`, and `Delete`), unified for both `Details →` and `[Scale]` history rows, independent per-profile unit pickers in `Settings → Profile`, and lightweight `Settings → Smart Scale` status card with remote `Sync Scale Now`.

## Tasks
- [x] **Room & Sync Updates (`android_app/`):**
  - Store `weight_unit`, `height_unit`, `tape_unit` on `UserProfileEntity` and `ratings_json` on `BodyWeightEntity` via additive Room migration (updating exported schema JSON and `SyncMappers.kt`).
  - Update `UnitFormatter` so weight/derived scale masses follow `weightUnit` (`kg`/`lb`), height follows `heightUnit` (`cm`/`ft_in`), and tape follows `tapeUnit` (`cm`/`in`).
  - Add lightweight Retrofit client calls for `GET /api/v1/scales` and `POST /api/v1/scales/{mac}/sync` (server-only BLE trigger).
- [x] **`Body` Tab Redesign (`BodyLogsContent.kt`):**
  - Move unified range selector (`1D | 30D | 90D | 1Y | All`) to the top of `BodyLogsContent` driving Weight, Scale Composition, and (future) Tape Measurements together.
  - Merge `BodySummaryCard` + `ScaleRangeAndStatsCard` into one clean `WeightSummaryCard` with range-aware scrubbable sparkline, `[Smart Scale]` / `[Manual]` source tag, BMI badge, and `Min / Max / Mean / Med` footer (`1D` shows previous-weigh-in comparison instead).
  - Upgrade `ScaleCompositionCard` with Lean-vs-Fat visual bar, 2-column layout (`Body Fat`, `Skeletal Muscle`, `Visceral Fat`, `Lean Mass`, `Fat Mass`, `BMR`), polarity-aware rating pills (`High` muscle = Emerald; `High`/`Very High` fat = Amber/Rose), range deltas, and mixed-mode date stamp (`Latest Scale · <date>` when latest weight is manual).
  - Replace hardcoded English strings in `BodyLogsContent.kt` with `strings.xml` resources (`AD-007`).
- [x] **Unified Single-Page `ScaleDetailModalSheet` & Clean `HeightEntrySheet`:**
  - Build `ScaleDetailModalSheet` (`BodyScaleSheets.kt`) as one scrollable page with no tabs: `CompositionDonutCard` (`Skeletal Muscle`, `Bones & Organs`, `Body Fat` or `Internal Fat`), `Body Fat` / `Skeletal Muscle` cards, `BMI` & `Visceral Fat` `SpectrumGaugeCard`s with multi-line `FlowRow` range legends, `BMR` & `Body Age`, `Segmental Breakdown` (`Both Arms`, `Trunk`, `Both Legs` with `Skeletal Muscle` & `Body Fat` labels), `Indices & Ratios` (`FFMI`, `FMI`, `Skeletal Muscle / Body Fat`), and 3 stacked `TrendChartCard`s (`Lean vs Fat Mass`, `Body Fat & Skeletal Muscle`, `Visceral Fat`) synchronized with the modal header date on scrub, followed by `Slot` badge, editable `Notes`, `Save`, and `Delete`.
  - Unify `Details →` and `[Scale]` rows in `Recent Entries → Weight` to open the exact same `ScaleDetailModalSheet`; tapping `[Manual]` opens `WeightEntrySheet` (Date + Weight + optional BMI + Notes); `HeightEntrySheet` omits the redundant `Notes` field.
- [x] **`Settings → Profile` & `Settings → Smart Scale` (`SettingsScreen.kt`):**
  - Replace single `UnitSystemSelector` in `Edit Profile` / `Add Profile` with 3 independent segmented pickers (`Weight: kg | lb`, `Height: cm | ft/in`, `Body Tape: cm | in`).
  - Add `Settings → Smart Scale` section below `Watch` showing scale name, battery %, assigned slot, last synced time, daily attempt counter, and remote **`Sync Scale Now`** button (gracefully disabled when home server is unreachable).
- [x] **Tests & Local Verification Gate:**
  - Add unit/Compose tests for independent unit formatting, mixed-mode `Scale + Manual` state, rating pill polarity, and `ScaleDetailModalSheet` / `WeighInDetailSheet`.
  - Pass `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## Acceptance Criteria
- All 14 hardware metrics, 9 derived metrics (properly converted to `kg` or `lb`), and hardware rating badges render cleanly with zero hardcoded `kg` or hardcoded English strings.
- Logging a manual weight preserves the `ScaleCompositionCard` at the latest `ble_scale` date; manual-only profiles hide scale composition cards cleanly.
- `Settings → Smart Scale` displays synced server status and triggers a remote scale sync followed by mobile pull.
- Full Android Gradle verification gate passes cleanly.

## Evidence & Artifacts
- [`story-2.2-android-verification.txt`](./artifacts/story-2.2-android-verification.txt)
