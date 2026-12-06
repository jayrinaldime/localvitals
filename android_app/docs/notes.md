# Android Companion App Working Notes (`android_app/notes.md`)

> **Parent Context:** [`../notes.md`](../../notes.md) · [`../decisions.md`](../../decisions.md)  
> **Android Rules & Decisions:** [`./AGENTS.md`](./AGENTS.md) · [`./decisions.md`](./decisions.md)  
> **Implementation Backlog:** [`../epics/README.md`](../epics/README.md)

---

## 1. Specification Index
- **PRD:** [`prd.md`](./prd.md)
- **Architecture:** [`architectural_design.md`](./architectural_design.md)
- **Library & Tech Stack:** [`tech_stack.md`](./tech_stack.md)
- **Visual & UI Design:** [`ui_design.md`](./ui_design.md)
- **Coding, Linting & Testing Guidelines:** [`coding_and_testing_guidelines.md`](./coding_and_testing_guidelines.md)
- **Docker SDK Builder:** [`Dockerfile.builder`](./Dockerfile.builder)
- **CI/CD Workflow:** [`.github/workflows/android.yml`](../.github/workflows/android.yml)

---

## 2. Current Implementation Status
- **Phase 1 (Backend Sync API & CI/CD Foundation):** **Completed** on `feature/android-companion-app` (`core/src/core/sync/mobile.py`, `web_dashboard/backend/src/web_dashboard/routers/mobile_sync.py`, `Dockerfile.builder`, `.github/workflows/android.yml`, `.github/workflows/docker-publish.yml`, path-filtered `.github/workflows/deploy.yml`).
- **Epic 1 (Project Scaffold, Quality Toolchain & Design System):** **Completed** (`gradlew` 9.9.3, AGP 9.5.3, Kotlin 2.4.21, KSP 2.3.15, Compose BOM `2026.06.01`, Haze 2.2.0 `haze` + `haze-blur`, `WatchTheme` Dark/Light parity, `FloatingNavPill`, `StatusPill` + `SyncStatusBottomSheet`; 10/10 JVM tests passing).
- **Epic 2 (Local Persistence, Preferences & Offline Data Layer):** **Completed** (`WatchDatabase` v1 with 21 entities + exported `app/schemas/.../1.json`, 9 DAOs including reactive `getPendingCount()` & atomic `UserMigrationDao.remapLocalUserId`, `PreferencesRepository` DataStore wired into `MainActivity`/`WatchTheme`, `SecureTokenStore` with Android Keystore AES-GCM + injectable `CipherProvider`, `AvatarStorage` 256×256 WebP + Coil 3 `SingletonImageLoader.Factory`, `RetentionPruner` across `30..1095` days; 26/26 JVM & Robolectric tests passing).
- **Epic 3 (Bidirectional Server Sync, Onboarding & Settings):** **Completed** (`WatchApiService` + `WatchApiClientFactory` with redacted `Authorization` logging, `ServerEndpointResolver` 1.5s LAN → VPN fallback, `BleHandoffController` with API 35 `FLAG_INCLUDE_LOCATION_INFO` Wi-Fi callback + LAN fallback, `ConflictMerger` with `daily_notes` field merge + tombstones, `SyncCoordinator` foreground-only `ON_RESUME`/manual/post-save push-pull + avatar sync + `RetentionPruner`, Flow A Onboarding Wizard + `InitialSyncOverlay` + offline sentinel profile path, 5-section `SettingsScreen` + Photo Picker avatar editor + offline `AboutLibraries` `OpenSourceLicensesScreen`; 47/47 JVM & Robolectric tests passing, `ktlintCheck`/`detekt`/`lintDebug`/`assembleDebug` green).
- **Epic 4 (Offline-First Logs — Daily Notes & Body Tracking):** **Completed** (`DailyNoteModels`/`DailyNoteCodec` + `BodyMetricsCalculator`/`UnitFormatter` matching `core.queries.body` & `NapWindow` JSON contracts, `DailyNotesViewModel` with `baselineEntity` draft protection + partial sleep overrides + nap windows + tags + soft-delete tombstones, `BodyLogsViewModel` with `clientUuid` generation + canonical metric storage + local `UserProfileEntity.heightCm` sync, `LogsScreen` segmented `Daily Notes | Body` host with `PullToRefreshBox`, `DailyNotesContent` + Material 3 Date/Time pickers, `BodyLogsContent` with Compose `Canvas` 30-day sparkline & pending/synced badges, and `WeightEntrySheet`/`HeightEntrySheet`; 65/65 JVM & Robolectric tests passing, `ktlintCheck`/`detekt`/`lintDebug`/`assembleDebug` green).
- **Epic 5 (Direct Android BLE `HK13_XXXX` & Home Wi-Fi Handoff):** **Completed** (Pure Kotlin `ble/protocol/` with zero `android.*` imports + golden hex tests, serialized `AndroidGattTransport` `Mutex` + `CompletableDeferred` queue with API 33+/35+ non-deprecated GATT APIs + `TRANSPORT_LE` + 20s timeout/1 retry, `BleScanner` filtering `6e40fff0`/`HK13`, reusable `FakeWatchSimulator` + `FakeGattTransport`, `WatchBleManager` incremental backwalk + history-before-`0x01`-time-sync + `0x50`/`0x72` Find Watch + `desired_device_configs` reconciliation + live `0x69`/`0x6A` stream, and full `WatchScreen` 3-state UI + `BlePairingSheet` + `WatchSensorSettingsCard` + `LiveMeasurementBottomSheet` + optional `LocalProfileSetupScreen` watch pairing; 94/94 JVM & Robolectric tests passing, `ktlintCheck`/`detekt`/`lintDebug`/`assembleDebug` green). Ready for on-device Epic 5 UAT and **Epic 6**.
- **Epic 6 (Today Dashboard, Interactive Charts & v1.0 Release):** **Ongoing** — Stories 6.1 & 6.2 **Completed** (`DaySummaryBuilder` + `TodayViewModel` with Empty State zero-fabricated-metrics + Getting Started cards, Energy arc/sparkline, Sleep stage bar with `★` ground-truth badge, 2×2 vitals, Body snapshot, Note preview, offline strip, date stepper, Home/Away `PullToRefreshBox`; `MetricChartBuilder` + `MetricDetailViewModel` + `MetricDetailScreen` with 7 metric details, range chips, finger-drag scrub readout pill, stat cards, hypnogram; 129/129 JVM & Robolectric tests passing, `ktlintCheck`/`detekt`/`lintDebug`/`assembleDebug` green). Story 6.3 automated BLE→Dashboard E2E gate is green; the signed `android-v1.0.0` GitHub Release, Obtainium install, and live-hardware E2E matrix remain **user-run**.
- **Epic 7 (UI Consistency, Always-Available Watch Controls & Battery Insights):** **Completed** on branch `android-app-ui-update` — Shared pinned `WatchDateHeader` + calendar picker across `Today`, `Logs → Daily Notes`, and `MetricDetailScreen`, uniform 2×2 Today vitals grid, unified `WatchScreen` (`Find Watch`, `Sensor Settings`, `Battery Alerts` always available regardless of Home/Away), in-detail **"Measure Live"** (HR/SpO2/HRV/Stress, removed from `WatchScreen`), BLE-first Today/Logs pull-to-refresh, removed `StatusPill`/`SyncStatusBottomSheet`/manual sync buttons with sync diagnostics surfaced in `Settings → Server & Sync` (`AD-014`), configurable low-battery notifications (`LowBatteryAlertEvaluator` with `+5%` hysteresis + `WatchBatteryNotifier` + Watch-tab deep-link), tappable `WatchScreen` battery pill opening `MetricType.BATTERY` (`1D`/`7D`/`30D` history + charging markers + threshold line), and automatic Home Wi-Fi SSID detection + pre-fill on display in `ManageHomeWifiSheet` and `OnboardingHomeWifiCard` (`AD-015`). `ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, and `assembleDebug` all green (`JDK 21` + local SDK).
- **Profile Switching, Creation & Core Details (`android-app-ui-update`):** **Implemented** — `OnboardingViewModel` & `SyncCoordinator` cache all server profiles (`GET /api/v1/users`) while preserving local `PENDING_PUSH` edits, reconcile stale `SYNCED` watch assignments, scope `collectPendingTelemetryByMac` / `desired_device_configs` pushes to the active profile's assigned MACs, and send explicit `JsonNull` for cleared `birth_year`/`sex` (`AD-016`). `SettingsScreen` + `SettingsViewModel` support in-app profile switching (triggering full backfill when a profile has no `SyncCursorEntity`), creating new server profiles (`POST /api/v1/users`), linking offline (`-1L`) profiles to a server profile, and editing `birthYear` (`1900–2100` with `~Age` label) and `sex` (`Not set` / `Male` / `Female` / `Other`). `MainActivity` `ON_RESUME` runs Server sync → Watch BLE sync (`forceOverride = true`) → Server pushback if `updatedRows > 0`.
- **Epic 8 (Diet Core Schema, Sync API & Android Offline Data Layer — `android-diet`):** **Completed** — Added 6 user-owned diet ORM tables (`food_items`, `meal_combos`, `meal_combo_items`, `nutrition_goals`, `meal_entries`, `water_logs`) in `core/src/core/db/models.py`, goal-aware nutrition analytics (`compute_default_nutrition_goal`, all 5 `goal_type` alert polarities, Weekly Adaptive TDEE, smart item ranking, and 24h meal markers) in `core/src/core/queries/diet.py`, REST `/api/v1/diet/*` + optional Open Food Facts / VLM proxy + `#alcohol` `daily_notes` auto-tagging in `web_dashboard/backend/src/web_dashboard/routers/diet.py` & `core/src/core/sync/mobile.py` (89/89 backend tests green), and Android Room `v2` (`MIGRATION_1_2` + exported `2.json`), `DietDao`, `NutritionGoalCalculator`, `DietSyncHandler`, and `SyncCoordinator` wiring (`AD-017`; `ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug` all green).

---

## 3. Key Technical Reference

### Platform & Build
- **SDK:** `minSdk = 35` (Android 15+), `compileSdk = 37`, `targetSdk = 37` (Android 17), **JDK 21**.
- **Package:** `com.watchcompanion.app`
- **Build Environment:** Dockerized builder image `watch-android-builder:sdk37` built from [`Dockerfile.builder`](./Dockerfile.builder) with persistent named volume `watch-android-gradle-cache`.
- **Versioning:** CI injects `APP_VERSION_CODE` and `APP_VERSION_NAME` into `BuildConfig`; `AboutLibraries` generates offline open-source licenses at build time.
- **Distribution:** GitHub Releases (`android-v*` stable + `android-latest` rolling pre-release) for zero-account OTA updates via **Obtainium**. Configure the 4 release signing GitHub Secrets (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) before installing Epic 1's APK so every rolling `android-latest` build through `v1.0.0` shares the same signature and upgrades in place without wiping Room data.

### Backend Mobile Sync Contract (`web_dashboard`)
- `GET /api/v1/version` — lightweight reachability & LAN probe (`1.5s` timeout) + `sync_version`.
- `GET /api/v1/users` — profile list (including `avatar_updated_utc`, `unit_system`, `timezone`, `primary_watch_name`, `last_sync_utc`, `device_count`); `POST /api/v1/users` & `PUT /api/v1/users/{id}` for profile creation/updates.
- `GET / PUT / DELETE /api/v1/users/{id}/avatar` — `256×256` EXIF-stripped WebP profile avatar sync.
- `POST /api/v1/sync/mobile/push` — pushes `daily_notes`, `body_weight_logs`, `body_height_logs`, `desired_device_configs` (keyed by `(device_mac, config_key)`), and away-from-home watch telemetry (including `device_configs`); server resolves `daily_notes` via field-level merge and recomputes `energy_scores_5m`.
- `GET /api/v1/sync/mobile/pull` — pulls profile (including `avatar_updated_utc`), deltas (including `deleted_utc` tombstones), daily rollups, `energy_scores_5m`, and intraday telemetry bounded by `retention_days` (`30 | 90 | 180 | 365 | 730 | 1095`) with optional `page_days`/`cursor` (`has_more`, `next_cursor`) pagination.

### BLE Protocol & Mock Simulator (`HK13_XXXX`)
- **Primary 16-Byte Service:** `6e40fff0-b5a3-f393-e0a9-e50e24dcca9e` (Write `6e400002`, Notify `6e400003`); checksum `sum(bytes[0..14]) & 0xFF`, error flag `cmd & 0x80`.
- **BigData `0xBC` Service:** `de5bf728-d711-4e47-af26-65e3012a5dc7` (Notify `de5bf729`, Write `de5bf72a`); CRC-16/MODBUS (`0xFFFF` if empty) across MTU chunks.
- **DIS:** `0000180A-0000-1000-8000-00805F9B34FB` (`0x2A26` FW, `0x2A27` HW, `0x2A28` SW).
- **Mock Test Harness:** `FakeWatchSimulator` + `FakeGattTransport` in `app/src/test/` generate valid synthetic 16-byte & `0xBC` packets + fault injection for automated JVM regression testing across Epics 5 & 6.

### Verification Commands (Local Android SDK & JDK 21)
```bash
./gradlew ktlintFormat
./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug
```
