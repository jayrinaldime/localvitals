# Roadmap: Android App — Merge Watch into Settings & Move to Top-Right Profile Header

**Status:** Completed ([Epic 16](../../android_app/epics/done/epic-16-navigation-watch-settings-consolidation/README.md), `AD-024`, `AD-025`)  
**Target Area:** `android_app/` (`WatchTopBar`, `FloatingNavPill`, `WatchNavHost`, `SettingsScreen`, `WatchScreen`, `TodayScreen`, `WatchBatteryNotifier`)

---

## Problem Statement

1. **Watch tab is now purely device configuration:** After Epic 7 moved **Measure Live** (HR, SpO2, HRV, Stress) into `MetricDetailScreen` and removed manual sync buttons from `WatchScreen` (`AD-014`), the dedicated **Watch** bottom tab only contains hardware/configuration controls (battery pill → battery history, `Find Watch`, `Scan & Pair`, Watch Sensor Settings, and Battery Alerts).
2. **Settings doesn't need a permanent bottom-bar slot:** Both **Watch** and **Settings** are occasional configuration/account destinations rather than daily health-tracking views, yet they currently occupy half of the 4-tab `FloatingNavPill`.
3. **Underutilized top bar avatar:** `WatchTopBar` currently renders a non-clickable profile avatar next to the title on the left while leaving the top-right empty.

---

## Proposed Solution

### 1. Move Profile & Settings to Top-Right of `WatchTopBar`
- Update `WatchTopBar` (`StatusPill.kt`) so the **tab title** sits cleanly on the **left** and the **tappable Profile Avatar** (photo or initials circle, with an optional subtle low-battery indicator dot) sits on the **top-right**.
- Tapping the top-right profile avatar pushes `WatchRoute.Settings` as a full-screen destination with a standard `← Settings` top bar (hiding `FloatingNavPill` while inside Settings, just like `MetricDetailScreen`).

### 2. Streamline `FloatingNavPill` to Daily-Use Tabs Only
- Remove both `TopLevelTab.WATCH` and `TopLevelTab.SETTINGS` from `FloatingNavPill`.
- The floating pill now holds only daily health-tracking tabs (**Today** and **Logs** today), leaving clean room for upcoming daily tabs on the roadmap (e.g., **Workout**, **Diet**).
- While only 2 tabs are present, size/center `FloatingNavPill` gracefully (instead of stretching 2 tabs edge-to-edge) so the pill stays balanced and sleek.

### 3. Merge Watch Controls into `SettingsScreen` (Profile First, Then Watch)
Organize `SettingsScreen` from personal identity → hardware → server → app:

1. **Profile** — Active profile summary card (avatar, name, units, age/sex; tap to switch/edit/create profiles).
2. **Watch** *(merged from `WatchScreen`)* —
   - Feedback banner (when a BLE action or pairing message is active).
   - **If unpaired:** `WatchEmptyStateCard` (`Scan & Pair HK13_XXXX` opening `BlePairingSheet`) + hint.
   - **If paired:** `WatchPairedCard` (watch name, tappable battery pill → `MetricType.BATTERY` history, relative last-sync age, and `Find Watch` action).
   - **Watch Sensor Settings** (`WatchSensorSettingsCard`) & **Battery Alerts** (`WatchBatteryAlertsCard`) — either inline right under the paired watch card or behind a clean sub-row/collapsible section (TBD before implementation).
3. **Server & Sync** — Server URLs, connection status, last watch/server sync diagnostics, pending count.
4. **Home Wi-Fi** — Home Wi-Fi SSID management for LAN server sync routing.
5. **Offline Storage** — Local retention window (`1M`–`3Y`) and local DB size.
6. **Theme & About** — `System` / `Light` / `Dark` selector, app version, and Open-Source Licenses.

### 4. Update Deep-Links & Cross-Tab Actions
- **Low-Battery Notification Deep-Link (`WatchBatteryNotifier` / `MainActivity` / `WatchNavHost`):** Route notification taps to `WatchRoute.Settings` (or directly to `MetricType.BATTERY`) instead of the removed `Watch` tab.
- **Today Empty State (`TodayScreen` "Pair a Watch" Getting Started card):** Navigate to `WatchRoute.Settings` (and optionally open `BlePairingSheet` directly) instead of `TopLevelTab.WATCH`.
- **Future BLE Device Extensibility:** Placing watch hardware right below **Profile** inside Settings creates a natural home for future BLE sensors on the roadmap (Smart Scale, Blood Pressure Monitor, Pulse Oximeter, Smart Tape Measure, BGM, Body Thermometer) without adding bottom-bar clutter.

---

## Open Design Question

- **Watch Sensor Settings & Battery Alerts placement:** Should `WatchSensorSettingsCard` and `WatchBatteryAlertsCard` appear **inline** directly below the paired watch card in `Settings`, or be **collapsed / behind a sub-row** (e.g., tapping `Sensor Settings & Alerts ›` on the Watch card) to keep the main `Settings` scroll compact as more BLE devices are added later?

---

## Acceptance Criteria

- [ ] `FloatingNavPill` renders only daily-use tabs (`Today`, `Logs`) with clean compact proportions and no `Watch` or `Settings` tab.
- [ ] `WatchTopBar` displays the tab title on the left and a tappable **Profile Avatar** on the top-right that opens `WatchRoute.Settings`.
- [ ] `SettingsScreen` opens as a pushed destination with a `←` back bar (hiding `FloatingNavPill`) and displays **Profile** first, followed immediately by **Watch** hardware (paired watch card with tappable battery pill & `Find Watch`, or `Scan & Pair` when unpaired), Sensor Settings, and Battery Alerts, followed by Server & Sync, Home Wi-Fi, Offline Storage, and Theme & About.
- [ ] Pairing (`BlePairingSheet`), `Find Watch`, Battery History navigation (`MetricType.BATTERY`), Sensor Settings, and Low-Battery Alerts all remain fully functional from `Settings`.
- [ ] Low-battery notification deep-links and Today's "Pair a Watch" empty-state CTA navigate cleanly without referencing the removed `Watch` tab.
- [ ] `android_app/docs/ui_design.md` and automated unit/UI tests are updated to reflect the new header navigation, 2-tab floating pill, and merged Settings layout.
