# LocalVitals — Completed & Archived Epics (Epics 1–21)

> **Master Epics Index:** [`../README.md`](../README.md)  
> **Reference Specs:** [`android_app/docs/prd.md`](../../android_app/docs/prd.md) · [`android_app/docs/architectural_design.md`](../../android_app/docs/architectural_design.md) · [`android_app/docs/tech_stack.md`](../../android_app/docs/tech_stack.md) · [`android_app/docs/ui_design.md`](../../android_app/docs/ui_design.md) · [`android_app/docs/coding_and_testing_guidelines.md`](../../android_app/docs/coding_and_testing_guidelines.md)  
> **Decisions:** `D-020`, `D-021` ([`docs/decisions.md`](../../docs/decisions.md)) · [`android_app/docs/decisions.md`](../../android_app/docs/decisions.md)

---

## Completed Prerequisite (Phase 1 — Done on `feature/android-companion-app`)

The following server and CI/CD foundation is **implemented and verified** (`uv run pytest`, `ruff`, `black`, `mypy`):
- Additive `client_uuid` and `deleted_utc` tombstone columns + `mobile_sync_clients` table in `core/`.
- Bidirectional mobile sync API (`POST /api/v1/sync/mobile/push` and `GET /api/v1/sync/mobile/pull`) in `web_dashboard/`.
- Path-filtered `.github/workflows/deploy.yml`, `.github/workflows/docker-publish.yml` (GHCR), `android_app/Dockerfile.builder`, and `.github/workflows/android.yml` (Obtainium GitHub Releases).

---

## Completed / Archived Epics Index

| Epic | Phase | Stories | Status | Link |
| --- | --- | --- | --- | --- |
| **Epic 1:** Project Scaffold, Quality Toolchain & Design System | Phase 2 | 3 | `[x]` Completed | [`epic-01-scaffold-design-system/README.md`](./epic-01-scaffold-design-system/README.md) |
| **Epic 2:** Local Persistence, Preferences & Offline Data Layer | Phase 2 | 3 | `[x]` Completed | [`epic-02-local-persistence/README.md`](./epic-02-local-persistence/README.md) |
| **Epic 3:** Bidirectional Server Sync, Onboarding & Settings | Phase 2 | 4 | `[x]` Completed | [`epic-03-sync-and-onboarding/README.md`](./epic-03-sync-and-onboarding/README.md) |
| **Epic 4:** Offline-First Logs (Daily Notes & Body Tracking) | Phase 2 | 2 | `[x]` Completed | [`epic-04-offline-logs/README.md`](./epic-04-offline-logs/README.md) |
| **Epic 5:** Direct Android BLE (`HK13_XXXX`) & Home Wi-Fi Handoff | Phase 3 | 4 | `[x]` Completed | [`epic-05-ble-and-handoff/README.md`](./epic-05-ble-and-handoff/README.md) |
| **Epic 6:** Today Dashboard, Interactive Charts & v1.0 Release | Phase 4 | 3 | `[~]` Ongoing | [`epic-06-dashboard-charts-release/README.md`](./epic-06-dashboard-charts-release/README.md) |
| **Epic 7:** UI Consistency, Always-Available Watch Controls & Battery Insights | Phase 5 | 4 | `[x]` Completed | [`epic-07-ui-polish-watch-controls-battery/README.md`](./epic-07-ui-polish-watch-controls-battery/README.md) |
| **Epic 8:** Diet Core Schema, Sync API & Android Offline Data Layer | Phase 6 (Diet) | 3 | `[x]` Completed | [`epic-08-diet-core-and-backend/README.md`](./epic-08-diet-core-and-backend/README.md) |
| **Epic 9:** Android `Logs → Diet` UI, Goal Modes & 1-Tap Smart Picker | Phase 6 (Diet) | 3 | `[x]` Completed | [`epic-09-diet-android-ui-and-picker/README.md`](./epic-09-diet-android-ui-and-picker/README.md) |
| **Epic 10:** Android CameraX Barcode, EN/JP Nutrition Facts OCR & Vision AI | Phase 6 (Diet) | 3 | `[x]` Completed | [`epic-10-diet-camera-scanning-ocr-ai/README.md`](./epic-10-diet-camera-scanning-ocr-ai/README.md) |
| **Epic 11:** Web Dashboard `/diet`, 24h Meal Markers & `watch-health` Skill | Phase 6 (Diet) | 3 | `[x]` Completed | [`epic-11-diet-web-dashboard-and-skill/README.md`](./epic-11-diet-web-dashboard-and-skill/README.md) |
| **Epic 12:** Workout Core Schema, `0x77`/`0x78` BLE Protocol & Offline Data Layer | Phase 7 (Gym & Workouts) | 3 | `[x]` Completed | [`epic-12-workout-core-ble-and-sync/README.md`](./epic-12-workout-core-ble-and-sync/README.md) |
| **Epic 13:** Android `Workout` Tab, Weekly Split Schedule & Active Session Checklist | Phase 7 (Gym & Workouts) | 3 | `[x]` Completed | [`epic-13-workout-android-schedule-and-checklist/README.md`](./epic-13-workout-android-schedule-and-checklist/README.md) |
| **Epic 14:** Android Strength Per-Set UI & Cardio `0x77`/`0x78` Live HR UI | Phase 7 (Gym & Workouts) | 3 | `[x]` Completed | [`epic-14-workout-android-strength-and-cardio-ui/README.md`](./epic-14-workout-android-strength-and-cardio-ui/README.md) |
| **Epic 15:** Web Dashboard `/workouts`, 24h Overlays & `watch-health` AI Planner | Phase 7 (Gym & Workouts) | 3 | `[x]` Completed | [`epic-15-workout-web-dashboard-and-skill/README.md`](./epic-15-workout-web-dashboard-and-skill/README.md) |
| **Epic 16:** Navigation Simplification — Top-Right Profile Header & Watch-in-Settings Consolidation | Phase 8 (Nav Polish) | 3 | `[x]` Completed | [`epic-16-navigation-watch-settings-consolidation/README.md`](./epic-16-navigation-watch-settings-consolidation/README.md) |
| **Epic 17:** Unified `Snap / Scan` & Meal Photo Inbox (Multi-Angle + GPS + AI Skill) | Phase 9 (Diet Photo Inbox) | 5 | `[x]` Completed | [`epic-17-meal-photo-inbox-and-unified-snap/README.md`](./epic-17-meal-photo-inbox-and-unified-snap/README.md) |
| **Epic 18:** Direct Mobile Open Food Facts Barcode Lookup (Per-Profile Setting) | Phase 10 (Direct Mobile OFF) | 3 | `[x]` Completed | [`epic-18-direct-mobile-open-food-facts/README.md`](./epic-18-direct-mobile-open-food-facts/README.md) |

---

## Archived Stories Overview (58 Stories)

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
- `[x]` **Story 8.1:** [Core Diet ORM Schema, Goal Budgets & Adaptive TDEE (`core/`)](./epic-08-diet-core-and-backend/story-8.1-core-diet-orm-and-analytics.md)
- `[x]` **Story 8.2:** [Diet REST API, Mobile Bidirectional Sync & Lookup Proxy (`web_dashboard/`)](./epic-08-diet-core-and-backend/story-8.2-diet-rest-api-and-mobile-sync.md)
- `[x]` **Story 8.3:** [Android Room Diet Entities, DAOs & `SyncCoordinator` Wiring (`android_app/`)](./epic-08-diet-core-and-backend/story-8.3-android-room-diet-entities-and-sync.md)

### Epic 9 — Android `Logs → Diet` UI, Goal Modes & 1-Tap Smart Picker
- `[x]` **Story 9.1:** [`Logs` Segmented Toggle (`Diet | Notes | Body`) & Diet Today UI](./epic-09-diet-android-ui-and-picker/story-9.1-logs-segmented-toggle-and-diet-today.md)
- `[x]` **Story 9.2:** [1-Tap Smart Food Picker (`★ Favorites`, Multipliers & Saved Combos)](./epic-09-diet-android-ui-and-picker/story-9.2-smart-food-picker-favorites-and-combos.md)
- `[x]` **Story 9.3:** [Manual Entry, AI Plain-Text Estimator & Goal Mode Settings Sheet](./epic-09-diet-android-ui-and-picker/story-9.3-manual-entry-ai-text-and-goal-settings.md)

### Epic 10 — Android CameraX Barcode, EN/JP Nutrition Facts OCR & Vision AI
- `[x]` **Story 10.1:** [Barcode Scanner (`UPC`/`EAN`/`JAN-13`) & Tiered Open Food Facts Lookup](./epic-10-diet-camera-scanning-ocr-ai/story-10.1-barcode-scanner-and-tiered-off-lookup.md)
- `[x]` **Story 10.2:** [Multi-Language Nutrition Facts Label OCR (English & Japanese)](./epic-10-diet-camera-scanning-ocr-ai/story-10.2-nutrition-facts-ocr-en-jp.md)
- `[x]` **Story 10.3:** [Front-of-Pack / Meal Photo Identification & VLM Fallback](./epic-10-diet-camera-scanning-ocr-ai/story-10.3-front-of-pack-photo-and-vlm-fallback.md)

### Epic 11 — Web Dashboard `/diet`, 24h Meal Markers & `watch-health` Skill
- `[x]` **Story 11.1:** [Web `/diet` Page, Goal Mode Settings & Calorie Balance Charts](./epic-11-diet-web-dashboard-and-skill/story-11.1-web-diet-page-and-goal-settings.md)
- `[x]` **Story 11.2:** [24h Synchronized Timeline Meal Markers & Desktop Food Library](./epic-11-diet-web-dashboard-and-skill/story-11.2-24h-meal-markers-and-food-library.md)
- `[x]` **Story 11.3:** [`watch-health` Skill Integration, Health Report & `watchctl diet` CLI](./epic-11-diet-web-dashboard-and-skill/story-11.3-watch-health-skill-and-cli-integration.md)

### Epic 12 — Workout Core Schema, `0x77`/`0x78` BLE Protocol & Offline Data Layer
- `[x]` **Story 12.1:** [`HK13_XXXX` Live `0x77`/`0x78` Hardware Verification & Pure-Kotlin BLE Protocol (`core/` + `android_app/ble/`)](./epic-12-workout-core-ble-and-sync/story-12.1-ble-0x77-0x78-verification-and-protocol.md)
- `[x]` **Story 12.2:** [Core 8-Table Workout ORM, PR/Volume Analytics, Calorie Reconciliation & Beginner Seed Catalog (`core/`)](./epic-12-workout-core-ble-and-sync/story-12.2-core-workout-orm-analytics-and-seed.md)
- `[x]` **Story 12.3:** [Workout REST API, Mobile Bidirectional Sync & Android Room Entities/DAOs (`web_dashboard/` + `android_app/`)](./epic-12-workout-core-ble-and-sync/story-12.3-workout-rest-api-mobile-sync-and-room.md)

### Epic 13 — Android `Workout` Tab, Weekly Split Schedule & Active Session Checklist
- `[x]` **Story 13.1:** [5th `Workout` Nav Tab, Weekly Split Schedule, Goal/Why Card & Readiness Nudge](./epic-13-workout-android-schedule-and-checklist/story-13.1-workout-tab-schedule-and-readiness-nudge.md)
- `[x]` **Story 13.2:** [Offline Exercise Catalog (Beginner Seed + Custom CRUD) & Workout Plan Builder](./epic-13-workout-android-schedule-and-checklist/story-13.2-manage-exercises-and-workout-plans-offline.md)
- `[x]` **Story 13.3:** [Active Scheduled Workout Checklist (Non-Linear Execution, Remaining Counter & Session Save)](./epic-13-workout-android-schedule-and-checklist/story-13.3-active-workout-checklist-and-session-lifecycle.md)

### Epic 14 — Android Strength Per-Set UI & Cardio `0x77`/`0x78` Live HR UI
- `[x]` **Story 14.1:** [Strength Execution UI (Independent Per-Set Weight/Reps/Timed Holds, `form_cues`, Auto-Progression & YouTube Demo)](./epic-14-workout-android-strength-and-cardio-ui/story-14.1-strength-per-set-ui-and-auto-progression.md)
- `[x]` **Story 14.2:** [Per-Exercise Rest Timer & Foreground BLE Workout Service (`0x77`/`0x78`, 5s HR Cadence, Reconnect & Handoff Priority)](./epic-14-workout-android-strength-and-cardio-ui/story-14.2-rest-timer-and-foreground-ble-workout-service.md)
- `[x]` **Story 14.3:** [Cardio / Treadmill Live HR UI (Tanaka HR Zones, Rolling Sparkline, Target Zone Drift Alerts & Calories)](./epic-14-workout-android-strength-and-cardio-ui/story-14.3-cardio-treadmill-live-hr-zone-drift-and-calories.md)

### Epic 15 — Web Dashboard `/workouts`, 24h Overlays & `watch-health` AI Planner
- `[x]` **Story 15.1:** [Web `/workouts` Page: Session History, Per-Machine PRs & Weekly Muscle/Sub-Muscle Volume Charts](./epic-15-workout-web-dashboard-and-skill/story-15.1-web-workouts-history-prs-and-weekly-volume.md)
- `[x]` **Story 15.2:** [Web Desktop Plan & Weekly Schedule Builder + 24h Synchronized Timeline Workout HR & Calorie Overlays](./epic-15-workout-web-dashboard-and-skill/story-15.2-web-plan-schedule-builder-and-24h-overlay.md)
- `[x]` **Story 15.3:** [`watch-health` Skill Integration, Health Report Workout Context & AI-Generated Plan Authoring](./epic-15-workout-web-dashboard-and-skill/story-15.3-watch-health-skill-and-ai-workout-planner.md)

### Epic 16 — Navigation Simplification: Top-Right Profile Header & Watch-in-Settings Consolidation
- `[x]` **Story 16.1:** [Top-Right Profile Header Navigation & Streamlined Daily `FloatingNavPill`](./epic-16-navigation-watch-settings-consolidation/story-16.1-top-right-profile-header-and-daily-nav-pill.md)
- `[x]` **Story 16.2:** [Merge Watch Hardware, Sensor Settings & Battery Alerts into `SettingsScreen`](./epic-16-navigation-watch-settings-consolidation/story-16.2-merge-watch-controls-into-settings-screen.md)
- `[x]` **Story 16.3:** [Deep-Link Migration, Cross-Tab CTAs, Cleanup & Automated Verification](./epic-16-navigation-watch-settings-consolidation/story-16.3-deeplinks-cleanup-docs-and-verification.md)

### Epic 17 — Unified `Snap / Scan` & Meal Photo Inbox (Multi-Angle + GPS + AI Skill)
- `[x]` **Story 17.1:** [Backend Schema, Sync & Photo Upload/Serve API](./epic-17-meal-photo-inbox-and-unified-snap/story-17.1-backend-schema-sync-and-photo-api.md)
- `[x]` **Story 17.2:** [Android Room v4, EXIF/GPS Photo Storage & Image Upload Sync](./epic-17-meal-photo-inbox-and-unified-snap/story-17.2-android-room-v4-storage-gps-and-image-sync.md)
- `[x]` **Story 17.3:** [Android Unified `Snap / Scan` Smart Cascade & Share Sheet Import](./epic-17-meal-photo-inbox-and-unified-snap/story-17.3-android-unified-snap-scan-and-share-sheet.md)
- `[x]` **Story 17.4:** [Android In-Slot Pending Meals & Logged Meal Photo Gallery](./epic-17-meal-photo-inbox-and-unified-snap/story-17.4-android-in-slot-pending-meals-and-detail-gallery.md)
- `[x]` **Story 17.5:** [Web `/diet` Meal Photos, `watch-health` Skill & Verification](./epic-17-meal-photo-inbox-and-unified-snap/story-17.5-web-diet-photos-watch-health-skill-and-verification.md)

### Epic 18 — Direct Mobile Open Food Facts Barcode Lookup (Per-Profile Setting)
- `[x]` **Story 18.1:** [Per-Profile Open Food Facts Preference & Direct Open Food Facts HTTP Client](./epic-18-direct-mobile-open-food-facts/story-18.1-per-profile-off-preference-and-direct-client.md)
- `[x]` **Story 18.2:** [Priority-Ordered Parallel Barcode Lookup (`1 > 2 > 3`) & LAN/VPN Gate](./epic-18-direct-mobile-open-food-facts/story-18.2-parallel-priority-barcode-lookup-and-lan-vpn-gate.md)
- `[x]` **Story 18.3:** [Per-Profile Settings Toggle, Scanner Feedback & Verification Gate](./epic-18-direct-mobile-open-food-facts/story-18.3-settings-toggle-scanner-ux-and-verification.md)

### Epic 19 — Bluetooth Smart Scale Integration (Omron `KRD-703T` / `HBF-702T`)
- `[x]` **Epic 19 Index (6 stories):** [Bluetooth Smart Scale Integration](./epic-19-ble-smart-scale/README.md)

### Epic 20 — Omron Smart Scale UI Redesign, Independent Profile Units & Rating Badges
- `[x]` **Epic 20 Index (3 stories):** [Omron Smart Scale UI Redesign](./epic-20-omron-scale-ui-redesign/README.md)

### Epic 21 — Bluetooth Smart Body Tape Measure (Renpho `R-Y002`)
- `[x]` **Epic 21 Index (4 stories):** [Bluetooth Smart Body Tape Measure](./epic-21-ble-body-tape-measure/README.md)
