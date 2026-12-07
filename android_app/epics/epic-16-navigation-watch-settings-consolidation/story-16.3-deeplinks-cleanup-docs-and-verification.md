# Story 16.3: Deep-Link Migration, Cross-Tab CTAs, Cleanup & Automated Verification

**Epic:** [Epic 16 — Navigation Simplification: Top-Right Profile Header & Watch-in-Settings Consolidation](./README.md)  
**Roadmap Spec:** [`roadmap/android_merge_watch_into_settings.md`](../../../roadmap/android_merge_watch_into_settings.md)  
**Status:** `Completed`

## Scope
Migrate all remaining references to the removed `Watch` and `Settings` bottom tabs (low-battery notification deep-links, `TodayScreen` empty-state "Pair a Watch" CTA, placeholder screens, strings), update Android design/notes/decision docs, and run the full verification gate.

## Implementation Plan & Tasks

1. **Migrate Low-Battery Notification Deep-Link (`WatchBatteryNotifier.kt`, `MainActivity.kt`, `WatchNavHost.kt`):**
   - Update notification tap handling (`EXTRA_NAVIGATE_TAB` / `requestedTab`) so tapping a low-battery notification opens `WatchRoute.Settings` (accepting both `"settings"` and legacy `"watch"` intent extras for safety during in-place upgrades).

2. **Migrate `TodayScreen` Empty-State Getting Started CTAs (`TodayScreen.kt`, `WatchNavHost.kt`):**
   - Update `TodayScreen`'s **"Pair a Watch"** card and **"Connect Home Server"** card callbacks to navigate to `WatchRoute.Settings` (removing any `TopLevelTab.WATCH` or `TopLevelTab.SETTINGS` references).

3. **Dead Code & Resource Cleanup:**
   - Remove obsolete `WatchScreen` standalone entry point (if fully replaced by reusable watch section composables), `WatchPlaceholderScreen`, `SettingsPlaceholderScreen` (if unused), and any unused strings/icons in `strings.xml`.
   - Verify no remaining code or tests reference `TopLevelTab.WATCH`, `TopLevelTab.SETTINGS`, or `WatchRoute.Watch`.

4. **Documentation, Roadmap Archival & Verification:**
   - Update [`android_app/docs/ui_design.md`](../../docs/ui_design.md) to document the 2-tab `FloatingNavPill`, top-right Profile Avatar header, and merged `SettingsScreen` layout.
   - Update [`android_app/docs/notes.md`](../../docs/notes.md) and append an `AD-XXX` entry to [`android_app/docs/decisions.md`](../../docs/decisions.md).
   - Move `roadmap/android_merge_watch_into_settings.md` to `roadmap/done/` and update `roadmap/README.md` upon completion (root `AGENTS.md` Rule 8).
   - Run full verification gate: `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` and save logs in `artifacts/`.

## Acceptance Criteria
- [ ] Tapping a low-battery watch notification opens `SettingsScreen` cleanly (and handles legacy `"watch"` extra gracefully).
- [ ] Tapping "Pair a Watch" or "Connect Home Server" in `TodayScreen`'s empty state navigates to `SettingsScreen`.
- [ ] No dead `Watch` / `Settings` bottom-tab routes, placeholders, or unused strings remain.
- [ ] `android_app/docs/ui_design.md`, `android_app/docs/notes.md`, and `android_app/docs/decisions.md` are updated, and the roadmap spec is archived to `roadmap/done/`.
- [ ] `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` passes with 100% green tests.

## Evidence & Artifacts
- [`artifacts/story-16.3-verification.log`](./artifacts/story-16.3-verification.log) — Full Gradle verification gate (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`) green after Story 16.3 cleanup and roadmap archival.
