# Android Companion App — Completed & Archived Epics (Epics 1–7)

> **Master Epics Index:** [`../README.md`](../README.md)  
> **Reference Specs:** [`android_app/prd.md`](../../docs/prd.md) · [`android_app/architectural_design.md`](../../docs/architectural_design.md) · [`android_app/tech_stack.md`](../../docs/tech_stack.md) · [`android_app/ui_design.md`](../../docs/ui_design.md) · [`android_app/coding_and_testing_guidelines.md`](../../docs/coding_and_testing_guidelines.md)  
> **Decisions:** `D-020`, `D-021` ([`decisions.md`](../../../decisions.md)) · [`android_app/docs/decisions.md`](../../docs/decisions.md)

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

---

## Archived Stories Overview (23 Stories)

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
