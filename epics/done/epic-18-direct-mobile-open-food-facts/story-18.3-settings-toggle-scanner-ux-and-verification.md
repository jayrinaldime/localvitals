# Story 18.3: Per-Profile Settings Toggle, Scanner Feedback & Verification Gate

**Epic:** [Epic 18 — Direct Mobile Open Food Facts Barcode Lookup (Per-Profile Setting)](./README.md)  
**Roadmap Spec:** [`roadmap/done/android_direct_open_food_facts.md`](../../../roadmap/done/android_direct_open_food_facts.md)  
**Status:** `Completed`

## Scope
Expose the per-profile **Open Food Facts Barcode Lookup** toggle in `SettingsScreen`, update scanner opt-out copy in `strings.xml`, verify everything with unit/UI tests and the full Android quality gate, and finalize docs/decisions.

## Implementation Plan & Tasks

1. **Settings ViewModel & Wiring (`SettingsViewModel.kt`, `WatchNavHost.kt`):**
   - Add `openFoodFactsEnabled: Boolean = true` to `SettingsUiState`, derived from `preferencesRepository.isOpenFoodFactsEnabled(activeProfile.userId)`.
   - Add `setOpenFoodFactsEnabled(enabled: Boolean)` in `SettingsViewModel` scoped to the active profile's `userId`.
   - Migrate the preference in `linkOfflineProfileToServer()` via `preferencesRepository.migrateOpenFoodFactsPreference(OFFLINE_USER_ID, targetProfile.userId)`.
   - Wire `onToggleOpenFoodFacts = settingsViewModel::setOpenFoodFactsEnabled` in `WatchNavHost.kt`.

2. **Settings UI (`SettingsScreen.kt`, `strings.xml`):**
   - Add a clean **Diet & Scanner** (or **Barcode Lookup**) `WatchCard` with a Material 3 `Switch` in `SettingsScreen`:
     - Title: `Open Food Facts Lookup`
     - Subtitle: explains that unknown barcodes are looked up via Open Food Facts (for this profile) and cached locally; turn off to use only your local Food Library and Label OCR.
     - Test tag: `settings_open_food_facts_switch`.
   - Update `diet_scanner_barcode_off_disabled` in `strings.xml` to:
     - `"Open Food Facts lookup is turned off for %1$s. Enable it in Settings or scan the nutrition label."`
   - Ensure zero hardcoded user-facing strings (`AD-007`).

3. **Tests, Verification & Docs:**
   - Extend `SettingsViewModelTest.kt` to verify toggling Open Food Facts updates only the active profile and reflects the new profile's value after switching profiles.
   - Update any existing `SettingsScreen` UI tests (`WatchScreenUiTest.kt`) with default/explicit callback wiring and assert the switch renders and toggles.
   - Run full verification gate:
     ```bash
     ./gradlew ktlintFormat
     ./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug
     ```
   - Save verification log in `artifacts/story-18.3-verification.md`.
   - Record decision `AD-XXX` in `android_app/docs/decisions.md`, update `android_app/docs/notes.md`, and archive `roadmap/android_direct_open_food_facts.md` into `roadmap/done/` (AGENTS.md Rule 8).

## Acceptance Criteria
- [x] Settings displays a per-profile **Open Food Facts Lookup** toggle (enabled by default) that updates immediately on profile switch.
- [x] Turning the toggle off causes unknown barcode scans to show the clear opt-out message with 1-tap **Scan Label (OCR)** handoff.
- [x] `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` passes with zero errors.
- [x] `android_app/docs/decisions.md`, `android_app/docs/notes.md`, and `roadmap/done/` are updated on completion.

## Evidence & Artifacts
- [`story-18.3-verification.log`](./artifacts/story-18.3-verification.log) — `./gradlew ktlintFormat && ./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` passing output (`SettingsViewModelTest` 4/4, `WatchScreenUiTest` 8/8, `BarcodeAndScannerFlowTest` 8/8).
