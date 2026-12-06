# Android Companion App — Master Epics & Implementation Plan

> **Target Component:** `android_app/` (Offline-First Native Kotlin + Jetpack Compose + Room Companion App)  
> **Reference Specs:** [`android_app/prd.md`](../docs/prd.md) · [`android_app/architectural_design.md`](../docs/architectural_design.md) · [`android_app/tech_stack.md`](../docs/tech_stack.md) · [`android_app/ui_design.md`](../docs/ui_design.md) · [`android_app/coding_and_testing_guidelines.md`](../docs/coding_and_testing_guidelines.md)  
> **Decisions:** `D-020`, `D-021` ([`decisions.md`](../../decisions.md))

---

## Completed Prerequisite (Phase 1 — Done on `feature/android-companion-app`)

The following server and CI/CD foundation is **already implemented and verified** (`uv run pytest`, `ruff`, `black`, `mypy`):
- Additive `client_uuid` and `deleted_utc` tombstone columns + `mobile_sync_clients` table in `core/`.
- Bidirectional mobile sync API (`POST /api/v1/sync/mobile/push` and `GET /api/v1/sync/mobile/pull`) in `web_dashboard/`.
- Path-filtered `.github/workflows/deploy.yml`, `.github/workflows/docker-publish.yml` (GHCR), `android_app/Dockerfile.builder`, and `.github/workflows/android.yml` (Obtainium GitHub Releases).

---

## Epic Dependency Flow

```mermaid
flowchart LR
    P1["Phase 1: Backend Sync API & CI/CD<br/>(Completed)"] --> E1["Epic 1: Scaffold,<br/>Toolchain & Design System"]
    E1 --> E2["Epic 2: Local Persistence,<br/>Prefs & Offline Data"]
    E2 --> E3["Epic 3: Bidirectional Sync,<br/>Handoff, Onboarding & Settings"]
    E3 --> E4["Epic 4: Offline Logs<br/>(Notes & Body)"]
    E3 --> E5["Epic 5: Direct BLE (HK13_XXXX)<br/>& Watch Controls"]
    E4 --> E6["Epic 6: Today Dashboard,<br/>Charts & v1.0 Release"]
    E5 --> E6
    E6 --> E7["Epic 7: UI Polish, Watch Controls<br/>& Battery Insights"]
    E7 --> E8["Epic 8: Diet Core Schema,<br/>Sync API & Room Layer"]
    E8 --> E9["Epic 9: Android Logs→Diet UI,<br/>Goal Modes & Smart Picker"]
    E9 --> E10["Epic 10: CameraX Barcode,<br/>EN/JP OCR & Vision AI"]
    E8 --> E11["Epic 11: Web /diet, 24h Meal<br/>Markers & watch-health Skill"]
    E7 --> E12["Epic 12: Workout Core Schema,<br/>0x77/0x78 BLE & Room Sync"]
    E12 --> E13["Epic 13: Android Workout Tab,<br/>Schedule & Active Checklist"]
    E13 --> E14["Epic 14: Strength Per-Set UI<br/>& Cardio 0x77/0x78 Live HR"]
    E12 --> E15["Epic 15: Web /workouts, 24h<br/>Overlays & AI Plan Builder"]
    E7 --> E16["Epic 16: Top-Right Profile Header<br/>& Watch-in-Settings"]
```

---

## Epic Review, Automated Unit Tests & On-Device Testing Gate

Every epic enforces two complementary verification gates before moving on:
1. **Automated Unit Test Gate (JVM / CI):** Every epic defines explicit **Automated Unit Test Criteria** run via `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug` (JUnit 5, `kotlinx-coroutines-test`, `MockWebServer`, `room-testing` + Robolectric, `compose-ui-test-junit4`) — including a reusable **`FakeWatchSimulator` + `FakeGattTransport`** mock Bluetooth generator that synthesizes valid `HK13_XXXX` 16-byte & `0xBC` BigData packets (and fault scenarios) so BLE sync, live measurements, Room ingestion, and UI rendering are 100% automatically verifiable without physical hardware.
2. **On-Device APK Testing Gate:** Every epic produces a buildable APK (GitHub Actions artifact / rolling `android-latest` Obtainium pre-release) with a **User Acceptance Criteria (On-Device APK Testing)** checklist inside that epic's `README.md` so you can test on your Android 15–17 phone and report feedback immediately.

---

## Master Epic Index

| Epic | Phase | Stories | Status | Link |
| --- | --- | --- | --- | --- |
| **Epic 1:** Project Scaffold, Quality Toolchain & Design System | Phase 2 | 3 | `[x]` Completed | [`epic-01-scaffold-design-system/README.md`](./epic-01-scaffold-design-system/README.md) |
| **Epic 2:** Local Persistence, Preferences & Offline Data Layer | Phase 2 | 3 | `[x]` Completed | [`epic-02-local-persistence/README.md`](./epic-02-local-persistence/README.md) |
| **Epic 3:** Bidirectional Server Sync, Onboarding & Settings | Phase 2 | 4 | `[x]` Completed | [`epic-03-sync-and-onboarding/README.md`](./epic-03-sync-and-onboarding/README.md) |
| **Epic 4:** Offline-First Logs (Daily Notes & Body Tracking) | Phase 2 | 2 | `[x]` Completed | [`epic-04-offline-logs/README.md`](./epic-04-offline-logs/README.md) |
| **Epic 5:** Direct Android BLE (`HK13_XXXX`) & Home Wi-Fi Handoff | Phase 3 | 4 | `[x]` Completed | [`epic-05-ble-and-handoff/README.md`](./epic-05-ble-and-handoff/README.md) |
| **Epic 6:** Today Dashboard, Interactive Charts & v1.0 Release | Phase 4 | 3 | `[~]` Ongoing | [`epic-06-dashboard-charts-release/README.md`](./epic-06-dashboard-charts-release/README.md) |
| **Epic 7:** UI Consistency, Always-Available Watch Controls & Battery Insights | Phase 5 | 4 | `[x]` Completed | [`epic-07-ui-polish-watch-controls-battery/README.md`](./epic-07-ui-polish-watch-controls-battery/README.md) |
| **Epic 8:** Diet Core Schema, Sync API & Android Offline Data Layer | Phase 6 (Diet) | 3 | `[ ]` Todo | [`epic-08-diet-core-and-backend/README.md`](./epic-08-diet-core-and-backend/README.md) |
| **Epic 9:** Android `Logs → Diet` UI, Goal Modes & 1-Tap Smart Picker | Phase 6 (Diet) | 3 | `[ ]` Todo | [`epic-09-diet-android-ui-and-picker/README.md`](./epic-09-diet-android-ui-and-picker/README.md) |
| **Epic 10:** Android CameraX Barcode, EN/JP Nutrition Facts OCR & Vision AI | Phase 6 (Diet) | 3 | `[ ]` Todo | [`epic-10-diet-camera-scanning-ocr-ai/README.md`](./epic-10-diet-camera-scanning-ocr-ai/README.md) |
| **Epic 11:** Web Dashboard `/diet`, 24h Meal Markers & `watch-health` Skill | Phase 6 (Diet) | 3 | `[ ]` Todo | [`epic-11-diet-web-dashboard-and-skill/README.md`](./epic-11-diet-web-dashboard-and-skill/README.md) |
| **Epic 12:** Workout Core Schema, `0x77`/`0x78` BLE Protocol & Offline Data Layer | Phase 7 (Gym & Workouts) | 3 | `[ ]` Todo | [`epic-12-workout-core-ble-and-sync/README.md`](./epic-12-workout-core-ble-and-sync/README.md) |
| **Epic 13:** Android `Workout` Tab, Weekly Split Schedule & Active Session Checklist | Phase 7 (Gym & Workouts) | 3 | `[ ]` Todo | [`epic-13-workout-android-schedule-and-checklist/README.md`](./epic-13-workout-android-schedule-and-checklist/README.md) |
| **Epic 14:** Android Strength Per-Set UI & Cardio `0x77`/`0x78` Live HR UI | Phase 7 (Gym & Workouts) | 3 | `[ ]` Todo | [`epic-14-workout-android-strength-and-cardio-ui/README.md`](./epic-14-workout-android-strength-and-cardio-ui/README.md) |
| **Epic 15:** Web Dashboard `/workouts`, 24h Overlays & `watch-health` AI Planner | Phase 7 (Gym & Workouts) | 3 | `[ ]` Todo | [`epic-15-workout-web-dashboard-and-skill/README.md`](./epic-15-workout-web-dashboard-and-skill/README.md) |
| **Epic 16:** Navigation Simplification — Top-Right Profile Header & Watch-in-Settings Consolidation | Phase 8 (Nav Polish) | 3 | `[ ]` Todo | [`epic-16-navigation-watch-settings-consolidation/README.md`](./epic-16-navigation-watch-settings-consolidation/README.md) |

---

## All Stories Overview (50 Stories)

### Epic 1 — Project Scaffold, Quality Toolchain & Design System
- `[x]` **Story 1.1:** [Gradle Project Scaffold, CI Toolchain & AppContainer](./epic-01-scaffold-design-system/story-1.1-gradle-scaffold-and-ci-toolchain.md)
- `[x]` **Story 1.2:** [Material 3 WatchTheme, Color Tokens & Theme Modes](./epic-01-scaffold-design-system/story-1.2-design-system-and-theme.md)
- `[x]` **Story 1.3:** [Navigation Shell, Frosted Pill Bar & Persistent Status Pill](./epic-01-scaffold-design-system/story-1.3-navigation-shell-and-status-pill.md)

### Epic 2 — Local Persistence, Preferences & Offline Data Layer
- `[x]` **Story 2.1:** [Room Database, Entities, DAOs & Schema Tests](./epic-02-local-persistence/story-2.1-room-database-entities-and-daos.md)
- `[x]` **Story 2.2:** [DataStore Preferences & Android Keystore AES-GCM Token Storage](./epic-02-local-persistence/story-2.2-datastore-preferences-and-keystore-token.md)
- `[x]` **Story 2.3:** [Offline WebP Avatar Storage & RetentionPruner](./epic-02-local-persistence/story-2.3-offline-avatar-storage-and-retention-pruner.md)

### Epic 3 — Bidirectional Server Sync, Onboarding & Settings
- `[x]` **Story 3.1:** [Retrofit API Client, Bearer Auth & LAN/VPN Routing](./epic-03-sync-and-onboarding/story-3.1-retrofit-api-client-and-lan-vpn-routing.md)
- `[x]` **Story 3.2:** [SyncCoordinator, Conflict Merger & Foreground Sync Lifecycle](./epic-03-sync-and-onboarding/story-3.2-sync-coordinator-conflict-merge-and-lifecycle.md)
- `[x]` **Story 3.3:** [First-Launch Onboarding Wizard & Initial Sync Overlay](./epic-03-sync-and-onboarding/story-3.3-onboarding-wizard-and-initial-sync-ui.md)
- `[x]` **Story 3.4:** [Settings Tab, Profile/Avatar Editor & Open-Source Licenses](./epic-03-sync-and-onboarding/story-3.4-settings-screen-profiles-and-diagnostics.md)

### Epic 4 — Offline-First Logs (Daily Notes & Body Tracking)
- `[x]` **Story 4.1:** [Daily Notes & Sleep Ground-Truth Offline Editor](./epic-04-offline-logs/story-4.1-daily-notes-and-sleep-ground-truth.md)
- `[x]` **Story 4.2:** [Body Weight & Height Tracker (Unit-Aware & Offline CRUD)](./epic-04-offline-logs/story-4.2-body-weight-height-tracker.md)

### Epic 5 — Direct Android BLE (`HK13_XXXX`) & Home Wi-Fi Handoff
- `[x]` **Story 5.1:** [Pure Kotlin BLE Protocol Port & Golden Hex Vector Tests](./epic-05-ble-and-handoff/story-5.1-pure-kotlin-ble-protocol-and-golden-tests.md)
- `[x]` **Story 5.2:** [Serialized Android BluetoothGatt Coroutine Transport](./epic-05-ble-and-handoff/story-5.2-bluetooth-gatt-coroutine-transport.md)
- `[x]` **Story 5.3:** [WatchBleManager & BleHandoffController Integration](./epic-05-ble-and-handoff/story-5.3-watch-ble-manager-and-handoff-controller.md)
- `[x]` **Story 5.4:** [Watch Tab UI, BLE Pairing, Sensor Settings & Live Measurement Sheet](./epic-05-ble-and-handoff/story-5.4-watch-tab-ui-and-live-measurement-sheet.md)

### Epic 6 — Today Dashboard, Interactive Charts & v1.0 Release
- `[x]` **Story 6.1:** [Today Dashboard (Empty & Populated States) & Pull-to-Refresh](./epic-06-dashboard-charts-release/story-6.1-today-dashboard-and-pull-to-refresh.md)
- `[x]` **Story 6.2:** [Level-2 Metric Detail Screens & Touch-Scrub Charts](./epic-06-dashboard-charts-release/story-6.2-metric-detail-screens-and-interactive-charts.md)
- `[~]` **Story 6.3:** [End-to-End Verification, Signed v1.0.0 Obtainium Release & Docs](./epic-06-dashboard-charts-release/story-6.3-e2e-verification-and-v1-release.md)

### Epic 7 — UI Consistency, Always-Available Watch Controls & Battery Insights
- `[x]` **Story 7.1:** [Date Header Consistency, Detail Date Switching & Uniform Vitals Grid](./epic-07-ui-polish-watch-controls-battery/story-7.1-date-header-detail-date-switching-and-vitals-grid.md)
- `[x]` **Story 7.2:** [Always-Available Watch Actions, In-Detail Live Measure & Seamless Sync](./epic-07-ui-polish-watch-controls-battery/story-7.2-always-available-watch-actions-and-seamless-sync.md)
- `[x]` **Story 7.3:** [Configurable Low-Battery Watch Notifications](./epic-07-ui-polish-watch-controls-battery/story-7.3-configurable-low-battery-watch-notifications.md)
- `[x]` **Story 7.4:** [Watch Battery History Detail View (`MetricType.BATTERY`)](./epic-07-ui-polish-watch-controls-battery/story-7.4-watch-battery-history-detail-view.md)

### Epic 8 — Diet Core Schema, Sync API & Android Offline Data Layer
- `[ ]` **Story 8.1:** [Core Diet ORM Schema, Goal Budgets & Adaptive TDEE (`core/`)](./epic-08-diet-core-and-backend/story-8.1-core-diet-orm-and-analytics.md)
- `[ ]` **Story 8.2:** [Diet REST API, Mobile Bidirectional Sync & Lookup Proxy (`web_dashboard/`)](./epic-08-diet-core-and-backend/story-8.2-diet-rest-api-and-mobile-sync.md)
- `[ ]` **Story 8.3:** [Android Room Diet Entities, DAOs & `SyncCoordinator` Wiring (`android_app/`)](./epic-08-diet-core-and-backend/story-8.3-android-room-diet-entities-and-sync.md)

### Epic 9 — Android `Logs → Diet` UI, Goal Modes & 1-Tap Smart Picker
- `[ ]` **Story 9.1:** [`Logs` Segmented Toggle (`Diet | Notes | Body`) & Diet Today UI](./epic-09-diet-android-ui-and-picker/story-9.1-logs-segmented-toggle-and-diet-today.md)
- `[ ]` **Story 9.2:** [1-Tap Smart Food Picker (`★ Favorites`, Multipliers & Saved Combos)](./epic-09-diet-android-ui-and-picker/story-9.2-smart-food-picker-favorites-and-combos.md)
- `[ ]` **Story 9.3:** [Manual Entry, AI Plain-Text Estimator & Goal Mode Settings Sheet](./epic-09-diet-android-ui-and-picker/story-9.3-manual-entry-ai-text-and-goal-settings.md)

### Epic 10 — Android CameraX Barcode, EN/JP Nutrition Facts OCR & Vision AI
- `[ ]` **Story 10.1:** [Barcode Scanner (`UPC`/`EAN`/`JAN-13`) & Tiered Open Food Facts Lookup](./epic-10-diet-camera-scanning-ocr-ai/story-10.1-barcode-scanner-and-tiered-off-lookup.md)
- `[ ]` **Story 10.2:** [Multi-Language Nutrition Facts Label OCR (English & Japanese)](./epic-10-diet-camera-scanning-ocr-ai/story-10.2-nutrition-facts-ocr-en-jp.md)
- `[ ]` **Story 10.3:** [Front-of-Pack / Meal Photo Identification & VLM Fallback](./epic-10-diet-camera-scanning-ocr-ai/story-10.3-front-of-pack-photo-and-vlm-fallback.md)

### Epic 11 — Web Dashboard `/diet`, 24h Meal Markers & `watch-health` Skill
- `[ ]` **Story 11.1:** [Web `/diet` Page, Goal Mode Settings & Calorie Balance Charts](./epic-11-diet-web-dashboard-and-skill/story-11.1-web-diet-page-and-goal-settings.md)
- `[ ]` **Story 11.2:** [24h Synchronized Timeline Meal Markers & Desktop Food Library](./epic-11-diet-web-dashboard-and-skill/story-11.2-24h-meal-markers-and-food-library.md)
- `[ ]` **Story 11.3:** [`watch-health` Skill Integration, Health Report & `watchctl diet` CLI](./epic-11-diet-web-dashboard-and-skill/story-11.3-watch-health-skill-and-cli-integration.md)

### Epic 12 — Workout Core Schema, `0x77`/`0x78` BLE Protocol & Offline Data Layer
- `[ ]` **Story 12.1:** [`HK13_XXXX` Live `0x77`/`0x78` Hardware Verification & Pure-Kotlin BLE Protocol (`core/` + `android_app/ble/`)](./epic-12-workout-core-ble-and-sync/story-12.1-ble-0x77-0x78-verification-and-protocol.md)
- `[ ]` **Story 12.2:** [Core 8-Table Workout ORM, PR/Volume Analytics, Calorie Reconciliation & Beginner Seed Catalog (`core/`)](./epic-12-workout-core-ble-and-sync/story-12.2-core-workout-orm-analytics-and-seed.md)
- `[ ]` **Story 12.3:** [Workout REST API, Mobile Bidirectional Sync & Android Room Entities/DAOs (`web_dashboard/` + `android_app/`)](./epic-12-workout-core-ble-and-sync/story-12.3-workout-rest-api-mobile-sync-and-room.md)

### Epic 13 — Android `Workout` Tab, Weekly Split Schedule & Active Session Checklist
- `[ ]` **Story 13.1:** [5th `Workout` Nav Tab, Weekly Split Schedule, Goal/Why Card & Readiness Nudge](./epic-13-workout-android-schedule-and-checklist/story-13.1-workout-tab-schedule-and-readiness-nudge.md)
- `[ ]` **Story 13.2:** [Offline Exercise Catalog (Beginner Seed + Custom CRUD) & Workout Plan Builder](./epic-13-workout-android-schedule-and-checklist/story-13.2-manage-exercises-and-workout-plans-offline.md)
- `[ ]` **Story 13.3:** [Active Scheduled Workout Checklist (Non-Linear Execution, Remaining Counter & Session Save)](./epic-13-workout-android-schedule-and-checklist/story-13.3-active-workout-checklist-and-session-lifecycle.md)

### Epic 14 — Android Strength Per-Set UI & Cardio `0x77`/`0x78` Live HR UI
- `[ ]` **Story 14.1:** [Strength Execution UI (Independent Per-Set Weight/Reps/Timed Holds, `form_cues`, Auto-Progression & YouTube Demo)](./epic-14-workout-android-strength-and-cardio-ui/story-14.1-strength-per-set-ui-and-auto-progression.md)
- `[ ]` **Story 14.2:** [Per-Exercise Rest Timer & Foreground BLE Workout Service (`0x77`/`0x78`, 5s HR Cadence, Reconnect & Handoff Priority)](./epic-14-workout-android-strength-and-cardio-ui/story-14.2-rest-timer-and-foreground-ble-workout-service.md)
- `[ ]` **Story 14.3:** [Cardio / Treadmill Live HR UI (Tanaka HR Zones, Rolling Sparkline, Target Zone Drift Alerts & Calories)](./epic-14-workout-android-strength-and-cardio-ui/story-14.3-cardio-treadmill-live-hr-zone-drift-and-calories.md)

### Epic 15 — Web Dashboard `/workouts`, 24h Overlays & `watch-health` AI Planner
- `[ ]` **Story 15.1:** [Web `/workouts` Page: Session History, Per-Machine PRs & Weekly Muscle/Sub-Muscle Volume Charts](./epic-15-workout-web-dashboard-and-skill/story-15.1-web-workouts-history-prs-and-weekly-volume.md)
- `[ ]` **Story 15.2:** [Web Desktop Plan & Weekly Schedule Builder + 24h Synchronized Timeline Workout HR & Calorie Overlays](./epic-15-workout-web-dashboard-and-skill/story-15.2-web-plan-schedule-builder-and-24h-overlay.md)
- `[ ]` **Story 15.3:** [`watch-health` Skill Integration, Health Report Workout Context & AI-Generated Plan Authoring](./epic-15-workout-web-dashboard-and-skill/story-15.3-watch-health-skill-and-ai-workout-planner.md)

### Epic 16 — Navigation Simplification: Top-Right Profile Header & Watch-in-Settings Consolidation
- `[ ]` **Story 16.1:** [Top-Right Profile Header Navigation & Streamlined Daily `FloatingNavPill`](./epic-16-navigation-watch-settings-consolidation/story-16.1-top-right-profile-header-and-daily-nav-pill.md)
- `[ ]` **Story 16.2:** [Merge Watch Hardware, Sensor Settings & Battery Alerts into `SettingsScreen`](./epic-16-navigation-watch-settings-consolidation/story-16.2-merge-watch-controls-into-settings-screen.md)
- `[ ]` **Story 16.3:** [Deep-Link Migration, Cross-Tab CTAs, Cleanup & Automated Verification](./epic-16-navigation-watch-settings-consolidation/story-16.3-deeplinks-cleanup-docs-and-verification.md)
