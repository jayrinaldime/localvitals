# Android Companion App Decisions Log (`android_app/decisions.md`)

A chronological record of Android-specific architectural, library, UI, BLE, and testing decisions (`AD-XXX`) and **why** we made each choice. Cross-repository / platform-wide decisions remain in [`docs/decisions.md`](../../docs/decisions.md).

---

## Summary Table

| ID | Date | Decision | Status |
| --- | --- | --- | --- |
| AD-001 | 2026-12-04 | Build offline-first Native Kotlin + Jetpack Compose + Room Android companion (`minSdk 35`, `compileSdk/targetSdk 37`) with bidirectional sync, 1M–3Y retention, Home Wi-Fi BLE handoff, and Obtainium GitHub Releases (mirrors `D-020`) | Accepted |
| AD-002 | 2026-12-05 | Standardize Android library stack: Room KSP, DataStore + Android Keystore AES-GCM, Retrofit + OkHttp + `kotlinx-serialization-json`, Native `BluetoothGatt` coroutine queue, Vico + Compose `Canvas`, Coil 3, Haze, Manual `AppContainer` DI (`WorkManager` deferred post-MVP per `AD-005`) (mirrors `D-021`) | Accepted |
| AD-003 | 2026-12-05 | Enforce 1:1 visual parity with `web_dashboard/frontend/src/index.css` (`dynamicColor = false`), `System`/`Light`/`Dark` theme modes, zero fabricated metrics, and 2-level mobile charting (glanceable cards → touch-scrub detail with fixed top readout pill) | Accepted |
| AD-004 | 2026-12-05 | Enforce `ktlint` (+ Compose rules) + `detekt` + `lintDebug`, dual Epic gates (Automated JVM Unit Test Gate + On-Device APK Testing Gate), and a reusable `FakeWatchSimulator` + `FakeGattTransport` mock BLE packet generator | Accepted |
| AD-005 | 2026-12-05 | Foreground-triggered sync only in MVP v1 (no periodic background BLE or server `WorkManager` sync); sync runs on app open/resume, pull-to-refresh, explicit button tap, and in-process after local writes when online | Accepted |
| AD-006 | 2026-12-05 | Pin Android toolchain to Gradle `9.9.3`, AGP `9.5.3` (built-in Kotlin), Kotlin `2.4.21`, KSP `2.3.15`, Compose BOM `2026.06.01`, and Haze `2.2.0` (`haze` + `haze-blur`) targeting `compileSdk = 37.0` / `jvmTarget = JVM_21` | Accepted |
| AD-007 | 2026-12-05 | Externalize all user-facing UI strings and plurals into `app/src/main/res/values/strings.xml` (`stringResource` / `pluralStringResource`) for clean multi-language localization (`values-xx/strings.xml`) | Accepted |
| AD-008 | 2026-12-05 | Use deterministic natural `session_key` (`userId|mac|isNap|startTsUtc`) with `ON UPDATE/DELETE CASCADE` for Room sleep sessions/segments, `OFFLINE_USER_ID = -1L` atomic remapping (`UserMigrationDao`), and an injectable `CipherProvider` for `SecureTokenStore` JVM testing | Accepted |
| AD-009 | 2026-12-05 | Use a volatile `BearerTokenProvider` cache for `AuthInterceptor` (avoiding `runBlocking`), `WifiSsidProvider` (API 35 `FLAG_INCLUDE_LOCATION_INFO` + LAN probe fallback) in `BleHandoffController`, and `SyncCoordinator` per-MAC telemetry batching with `ON_RESUME` foreground sync | Accepted |
| AD-010 | 2026-12-05 | Declare and request Android 17 (`targetSdk = 37`) `ACCESS_LOCAL_NETWORK` runtime permission before LAN server connection tests so RFC 1918 LAN HTTP requests are permitted | Accepted |
| AD-011 | 2026-12-05 | Protect `DailyNotesViewModel` drafts via `baselineEntity` diffing against spurious Room invalidations and mirror `core.queries.body` (`BodyMetricsCalculator`/`UnitFormatter`) on-device with local `UserProfileEntity.heightCm` sync | Accepted |
| AD-012 | 2026-12-05 | Keep `ble/protocol/` pure Kotlin (zero `android.*`), serialize native `BluetoothGatt` via `Mutex` + `CompletableDeferred`, run `0x01` time sync strictly after history pull, and guarantee `0x6A` live stop via `NonCancellable` + Compose lifecycle hooks | Accepted |
| AD-013 | 2026-12-05 | Render all Level-2 Metric Detail charts via Compose `Canvas` (`InteractiveChart`), keep aggregation pure-Kotlin (`MetricChartBuilder`/`DaySummaryBuilder`), and route Home/Away pull-to-refresh (`TodayViewModel`) | Accepted |
| AD-014 | 2026-12-06 | Decouple Watch BLE controls from `BleHandoffState`, unify pull-to-refresh, and remove persistent `StatusPill` | Accepted |
| AD-015 | 2026-12-06 | Auto-detect current Wi-Fi SSID on display (requesting `ACCESS_FINE_LOCATION` if needed) and pre-fill `ManageHomeWifiSheet` SSID input | Accepted |
| AD-016 | 2026-12-07 | Sync full server profile directory, scope pending device/battery pushes to active user's assigned MACs, and serialize explicit `JsonNull` for cleared `birth_year`/`sex` | Accepted |
| AD-017 | 2026-12-07 | Room `v2` (`MIGRATION_1_2`) for 6 diet tables keyed by `(user_id, client_uuid)` with `food_client_uuid`/`combo_client_uuid` sync resolution and `DietSyncHandler` extraction | Accepted |
| AD-018 | 2026-12-07 | Host Diet Today inside `Logs` 3-way `[ Diet | Notes | Body ]` toggle, extract `WatchRoute.FoodPicker` full-screen destination, and store `dietAutoTagAlcohol` in `PreferencesRepository` | Accepted |
| AD-019 | 2026-12-07 | Unified `WatchRoute.DietScanner` (CameraX `1.5.2` + ML Kit Barcode & Japanese/Latin OCR), tiered Room-first barcode cache, pure-Kotlin `NutritionLabelParser`, and `<= 1024px` EXIF-stripped VLM photo fallback | Accepted |
| AD-020 | 2026-12-07 | Workout `0x77`/`0x78` pure-Kotlin/Python codecs, 8-table Room `v3` (`MIGRATION_2_3`) keyed by `(user_id, client_uuid)` with `WorkoutHrSampleEntity` `user_id` scoping, and `WorkoutSyncHandler` / `mobile_workouts.py` | Accepted |
| AD-021 | 2026-12-07 | 5th `Workout` nav tab, deterministic `uuid5` `beginner_exercises.json` seeding, `WorkoutScheduleResolver` (`date_override` > `weekly`), `ReadinessNudgeEvaluator`, and non-linear Room-backed `ActiveWorkoutChecklistScreen` | Accepted |
| AD-022 | 2026-12-07 | `StrengthProgressionHelper`, `RestTimerController`, `WorkoutBleForegroundService` (`connectedDevice` + `BleHandoffController` active-workout override), and Tanaka `HrZoneCalculator` + `ZoneDriftMonitor` for `CardioExecutionScreen` | Accepted |
| AD-023 | 2026-12-07 | Web `/workouts` analytics & draft-protected split builder (`api/workouts.ts`), `TodayDashboardResponse.workouts` 24h HR/band overlay, `build_health_report()` workout summary, and `watch_api.py workouts save-plan` AI planner | Accepted |
| AD-024 | 2026-12-07 | Top-right `WatchTopBar` Profile Avatar entry to full-screen `SettingsScreen`, daily-only `FloatingNavPill` (`Today · Workout · Logs`), and Watch-in-Settings consolidation (`WatchSectionCallbacks.kt`) | Accepted |
| AD-025 | 2026-12-07 | Promote `Diet`, `Notes`, and `Body` into top-level `FloatingNavPill` tabs (`Today · Workout · Diet · Body · Notes`) and remove the `Logs` tab & 3-way segmented toggle | Accepted |
| AD-026 | 2026-12-09 | Room `v4` (`MIGRATION_3_4`) `pending_meal_photos`, unified `Snap / Scan` smart cascade (Barcode → OCR → Pending Meal), `ACTION_SEND`/`SEND_MULTIPLE` Share Sheet, and in-slot photo gallery | Accepted |
| AD-027 | 2026-12-09 | Per-profile `open_food_facts_disabled_user_ids` opt-out DataStore persistence (`-1L` migration) and standalone `HttpOpenFoodFactsClient` for Open Food Facts v2 | Accepted |
| AD-028 | 2026-12-09 | LAN/VPN-gated parallel `1 > 2 > 3` `BarcodeLookupRepository` arbitration (`SyncState.PENDING_PUSH` on Tier 3 hits) and per-profile Settings toggle | Accepted |
| AD-029 | 2026-12-18 | Renpho `R-Y002` pure-Kotlin codecs (`RenphoTapeCodecs`), zero-pairing `RenphoTapeBleClient`, Room `v7` (`MIGRATION_6_7`), `BodyMeasurementSyncHandler`, `TapeRulerDial`, `WatchRoute.TapeCapture`, and `Settings → Smart Tape Measure` | Accepted |
| AD-030 | 2026-12-28 | Amazfit Helio Strap (`zepp_helio_strap`) pure-Kotlin protocol stack (`ble/protocol/zepp/`), `ZeppHelioClient`, per-MAC Keystore `authKey` storage in `SecureTokenStore`, Room `v8` (`MIGRATION_7_8`), `HelioSyncHandler`, BLE HRS `0x2A37` live cardio streaming, `BleScanner` Helio detection, `HelioConfigHelpers`, and `WatchAlarmsSheet` | Accepted |
| AD-031 | 2026-12-28 | Wire `BlePairingSheet` 2-step `authKey` + ECDH verification, `WatchBleManager` `driverId` dispatch to `ZeppHelioSyncer`, dynamic `HelioSensorSettingsCard` + sync interval + `WatchAlarmsSheet`, and `Today`/`MetricDetailScreen` Room `v8` Helio charts (`MetricType.SKIN_TEMP`, `MetricType.RESPIRATORY_RATE`) | Accepted |

---

### AD-001: Offline-First Android Companion Architecture & Distribution (`D-020`)
- **Date:** 2026-12-04
- **Decision:** Implement `android_app/` as a native Kotlin + Jetpack Compose + Room companion targeting `minSdk = 35` (Android 15+) and `compileSdk/targetSdk = 37` (Android 17), syncing bidirectionally with `web_dashboard` via `/api/v1/sync/mobile/{push,pull}` (`client_uuid`, `deleted_utc` tombstones, LWW + `daily_notes` field-level merge), configurable `1M`–`3Y` local retention, Home Wi-Fi / LAN BLE handoff, and Dockerized CI/CD publishing APKs to GitHub Releases for Obtainium OTA updates.
- **Rationale:** Guarantees every current and future daily logging flow works offline away from home, eliminates third-party cloud lock-in and telemetry, and keeps Android CI isolated from server deploys via path filters.

### AD-002: Finalized Android Library & DI Stack (`D-021`)
- **Date:** 2026-12-05
- **Decision:** Standardize dependencies in [`tech_stack.md`](./tech_stack.md): Room + DAO (KSP, `exportSchema = true`), Jetpack DataStore + Android Keystore AES-GCM (replacing deprecated `EncryptedSharedPreferences`), Retrofit + OkHttp + `kotlinx-serialization-json`, Native `BluetoothGatt` behind a serialized `Mutex`/`CompletableDeferred` queue, Vico (`vico-compose-m3`) + Compose `Canvas`, Coil 3 + Android Photo Picker (`256×256` WebP in `filesDir/avatars/`), Haze, `AboutLibraries`, and Manual `AppContainer` DI (`WorkManager` background sync deferred post-MVP per `AD-005`).
- **Rationale:** Targeting `minSdk = 35` allows modern non-deprecated Android APIs with zero legacy wrappers, while Manual `AppContainer` DI and KSP keep Dockerized CI builds fast and transparent.

### AD-003: Visual Parity, Theme Modes & Touch-Scrub Charting
- **Date:** 2026-12-05
- **Decision:** Disable Android Material You wallpaper tinting (`dynamicColor = false`) so Dark (`#090C12`) and Light (`#F8FAFC`) palettes match `web_dashboard/frontend/src/index.css` 1:1 across `System` (default), `Light`, and `Dark` theme modes. Enforce `tnum` tabular numerals, zero fabricated metrics (`—` or explicit empty state), and a 2-level charting pattern where tapping any `Today` KPI card opens a full-width detail chart with finger-drag scrubbing into a fixed top readout pill.
- **Rationale:** Delivers visual continuity between desktop and mobile, prevents finger occlusion on touch screens, and maintains strict data honesty when telemetry is absent.

### AD-004: Automated Quality Toolchain, Dual Epic Gates & Mock BLE Simulator
- **Date:** 2026-12-05
- **Decision:** Enforce `ktlint` (`io.nlopez.compose.rules:ktlint`) + `detekt` + `lintDebug` + JUnit 5 / `MockWebServer` / `room-testing` + Robolectric in CI (`coding_and_testing_guidelines.md`), structure implementation into 6 Epics in [`../../epics/README.md`](../../epics/README.md) with both an **Automated Unit Test Gate** and an **On-Device APK Testing Gate** per epic, and build a reusable `FakeWatchSimulator` + `FakeGattTransport` test harness that generates synthetic `HK13_XXXX` 16-byte and `0xBC` BigData BLE packets with fault injection.
- **Rationale:** Ensures regressions are caught automatically on the JVM without requiring physical BLE hardware while giving the user an installable APK and structured test checklist after every epic for fast feedback.

### AD-005: Foreground-Triggered Sync Only (No Background Syncing in MVP v1)
- **Date:** 2026-12-05
- **Decision:** Keep all watch BLE sync and server HTTP sync strictly **foreground-triggered** in MVP v1 — no periodic background `WorkManager` jobs, no `connectedDevice` Foreground Service, and no `CompanionDeviceManager` background presence daemon. Server sync (`SyncCoordinator.syncNow()`) runs in-process via `applicationScope` on app open/resume (when reachable), on pull-to-refresh (`Today` / `Logs`), on explicit `Sync with Server` tap, and opportunistically after local writes while the app is open (staying safely queued in Room as `PENDING_PUSH` if offline). Watch BLE sync runs only on explicit foreground triggers (pull-to-refresh on `Today` when away, `Sync Watch Now`, or `Force Phone BLE Sync`).
- **Rationale:** Eliminates Android 15–17 Doze/Foreground-Service/persistent-notification complexity and background battery drain while preserving 100% offline-first reliability. Background `WorkManager` / `CompanionDeviceManager` sync can be added cleanly post-MVP if ever desired.

### AD-006: Pinned Gradle 9 / AGP 9 / Kotlin 2.4 / Compose BOM `2026.06.01` Toolchain Alignment
- **Date:** 2026-12-05
- **Decision:** Pin `android_app/` to Gradle `9.9.3`, AGP `9.5.3` (built-in Kotlin without `org.jetbrains.kotlin.android`), Kotlin `2.4.21`, KSP `2.3.15` (AGP 9 source-set compatible), Compose BOM `2026.06.01` (compatible with `compileSdk = 37.0` without requiring `37.1`), Haze `2.2.0` (`haze` + `haze-blur` using `hazeBlur` + `HazeBlurStyle`), and `jvmTarget = JVM_21` (instead of strict `jvmToolchain(21)` download coupling).
- **Rationale:** Verified green across both local JDK 21 + SDK 37 and the `watch-android-builder:sdk37` Docker CI image (`ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`), ensuring zero metadata or SDK minor-version mismatches.

### AD-007: Externalized Android String Resources for Multi-Language Localization
- **Date:** 2026-12-05
- **Decision:** Store all user-facing labels, titles, messages, format templates, and plural forms in `app/src/main/res/values/strings.xml` (using `stringResource(R.string.*)` and `pluralStringResource(R.plurals.*)` in Compose, and `translatable="false"` for universal symbols like `—` and `%`).
- **Rationale:** Enables adding future languages (e.g., `values-ja/strings.xml`, `values-es/strings.xml`) with zero Kotlin code refactoring and lets Android Lint catch missing translations or format-arg mismatches automatically.

### AD-008: Deterministic Sleep Session Keys, Offline Profile Remapping & Injectable AES-GCM CipherProvider
- **Date:** 2026-12-05
- **Decision:** Key `SleepSessionEntity` by deterministic natural `session_key = "$userId|$sourceDeviceMac|${if (isNap) 1 else 0}|$startTsUtc"` with `ForeignKey(onDelete = CASCADE, onUpdate = CASCADE)` on `SleepSegmentEntity` and in-place `@Upsert` in `TelemetryDao.upsertSleepSessionWithSegments`. Provide `UserMigrationDao.remapLocalUserId(fromUserId, toUserId)` to atomically migrate offline sentinel profiles (`OFFLINE_USER_ID = -1L`) across all user-owned Room tables when linking to a server. Abstract `AndroidKeyStore` AES-256-GCM behind a `CipherProvider` interface in `SecureTokenStore` so pure JVM unit tests verify real AES-GCM encryption, ciphertext persistence, and `GeneralSecurityException` corruption recovery without hardware Keystore.
- **Rationale:** Prevents Room autoincrement `REPLACE` from cascading deletes over `sleep_segments` during re-sync, makes `RetentionPruner` and offline-to-server profile linking atomic via SQLite foreign-key cascades, and keeps cryptographic token storage 100% unit-testable on the JVM.

### AD-009: Non-Blocking Bearer Token Cache, API 35 Wi-Fi Handoff Provider & Foreground Sync Coordinator
- **Date:** 2026-12-05
- **Decision:** Back `AuthInterceptor` with a `@Volatile` in-memory `BearerTokenProvider` refreshed asynchronously from `SecureTokenStore` before endpoint resolution/sync (avoiding `runBlocking` on OkHttp threads) while configuring `HttpLoggingInterceptor.redactHeader("Authorization")`. Abstract Wi-Fi SSID monitoring behind `WifiSsidProvider` using Android 15+ `ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO)` with automatic fallback to `ServerEndpointResolver`'s `1.5s` LAN `/api/v1/version` probe when SSID is unavailable (`"<unknown ssid>"`). Group away-from-home BLE telemetry by `source_device_mac` in `SyncCoordinator` (one `POST /api/v1/sync/mobile/push` per watch MAC), run paginated `page_days = 30` pulls with `ConflictMerger` inside atomic Room transactions, and trigger `SyncCoordinator.triggerForegroundSync()` strictly from `MainActivity` `ON_RESUME`, manual actions, and post-save hooks (`AD-005`).
- **Rationale:** Keeps OkHttp interceptors deadlock-free and leak-free, works reliably even when location permission is declined, matches `core/src/core/sync/mobile.py`'s single-MAC telemetry push contract cleanly, and keeps all network, conflict-merge, and handoff logic 100% unit-testable on the JVM.

### AD-010: Android 17 `ACCESS_LOCAL_NETWORK` Runtime Permission for LAN Sync
- **Date:** 2026-12-05
- **Decision:** Declare `android.permission.ACCESS_LOCAL_NETWORK` in `AndroidManifest.xml` and request it at runtime on API 37+ (`Build.VERSION.SDK_INT >= 37`) before executing `Test Connection` in Onboarding (`ServerSetupScreen`) and Settings (`ServerConfigSheet`). Use standard timeouts for explicit `Test Connection` while retaining the `1.5s` timeout for silent LAN reachability probes.
- **Rationale:** Android 17 (`targetSdk = 37`) blocks direct TCP/HTTP sockets to private RFC 1918 LAN addresses unless `ACCESS_LOCAL_NETWORK` is declared and granted at runtime.

### AD-011: Daily Notes Draft Protection (`baselineEntity`) & Client-Side Body Metrics Parity
- **Date:** 2026-12-05
- **Decision:** In `DailyNotesViewModel`, retain `baselineEntity` when hydrating a `(userId, localDate)` note so Room `InvalidationTracker` emissions for unrelated dates do not trigger false remote-update banners, while any real change to the active date while `hasUnsavedChanges` is true preserves the local draft and surfaces a non-destructive `Reload` banner. In `domain/BodyMetricsCalculator.kt` and `BodyLogsViewModel.kt`, mirror `core/src/core/queries/body.py` 1:1 (WHO BMI thresholds, 30-day delta anchor fallback, 7-day rolling averages, canonical metric Room persistence regardless of `UnitSystem`), and keep `UserProfileEntity.heightCm` locally synced on height upsert/soft-delete without marking `profileSyncState = PENDING_PUSH` (since the server automatically syncs `users.height_cm` when `body_height_logs` pushes).
- **Rationale:** Eliminates accidental data loss during foreground sync pulls, guarantees identical BMI and trend math offline and online, and avoids redundant profile push conflicts when logging height entries.

### AD-012: Pure-Kotlin BLE Protocol Split, Serialized `BluetoothGatt` Queue, Post-History `0x01` Sync & Guaranteed `0x6A` Stop
- **Date:** 2026-12-05
- **Decision:** Keep `com.watchcompanion.app.ble.protocol` 100% pure Kotlin (`zero android.* imports`) behind `GattTransport` / `WatchProtocolClient`, serialize all Android `BluetoothGatt` operations (`discoverServices`, `requestMtu`, `read`, `write`, `writeDescriptor`) through a single `Mutex` + `CompletableDeferred` queue with `BluetoothDevice.TRANSPORT_LE`, `20s` connect timeout + 1 retry (`D-012`), and non-deprecated API 33+/35+ callbacks. In `WatchBleManager.syncWatch()`, pull all pending watch history (`0x48`/`0x43`/`0x15`/`0x27`/`0x44`/`0x2A`/`0x49`/`0x37`/`0x39`) *before* sending `0x01` Time Sync and reconciling `desired_device_configs` via diff-aware Room upserts (`PENDING_PUSH`). For live `0x69` measurements, request `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT` only when opening `BlePairingSheet` and enforce `0x6A` stop via both `WatchBleManager`'s `NonCancellable` `finally` cleanup and `LiveMeasurementBottomSheet`'s `DisposableEffect` + `LifecycleEventEffect(ON_STOP)`.
- **Rationale:** Keeps every checksum, `0xBC` CRC-16/MODBUS frame, parser, and fake-watch simulation deterministic on the host JVM (`FakeWatchSimulator` + `FakeGattTransport`), avoids Android dual-mode `status = 133` races and leaked GATT client slots, prevents travel timezone changes from shifting un-pulled intraday buckets before download, and guarantees the watch's green/red PPG LED turns off even on coroutine cancellation, back press, or app backgrounding.

### AD-013: Unified Compose `Canvas` Chart Engine for Metric Details (Vico Kept for Future Use), Pure-Kotlin Aggregation & Home/Away Pull-to-Refresh Routing
- **Date:** 2026-12-05
- **Decision:** Render all 7 Level-2 Metric Detail charts (line / area / bars / min–max range / stacked sleep / hypnogram) with a single in-house `InteractiveChart` Compose `Canvas` composable (`ui/detail/MetricCharts.kt`) instead of mixing Vico (`vico-compose-m3` stays declared in `libs.versions.toml`). All range aggregation (`1D`/`7D`/`30D`, `30D`/`90D`/`1Y` for weight) lives in the pure-Kotlin `MetricChartBuilder` and all Today KPI resolution (intraday overlay → `DailyRollupEntity` fallback, `daily_notes` sleep override per `D-014`, steps priority `DailyActivitySummary` → rollup → `Activity15m` sum, resting HR = mean of lowest 3 five-minute samples) lives in `domain/DaySummaryBuilder`. `TodayViewModel.refresh()` routes `AtHome` → `SyncCoordinator.syncNow()` (never touches BLE) and `Away`/standalone → `WatchBleManager.syncWatch()`, falling back to `syncNow()` when no watch is paired or BLE is skipped/failed.
- **Rationale:** One drawing path gives identical finger-drag scrubbing (fixed top readout pill), `null`-gap handling (never fabricated zeros), dashed goal/resting/dip reference lines and `WatchTheme.colors.*` token usage across every chart, avoids Vico 3.x marker/scroll API coupling, and keeps every aggregation 100% JVM unit-testable. `WatchBleManager` already pushes via `SyncCoordinator`, so Away refresh does not double-sync the server.

---

### `AD-014` — Decouple Watch BLE Controls from `BleHandoffState`, Unify Pull-to-Refresh, and Remove Persistent `StatusPill`
- **Status:** Accepted (Epic 7, Story 7.2)
- **Decision:**
  1. `WatchScreen` always renders the unified paired-watch card (`Find Watch`, `Watch Sensor Settings`, and `Battery Alerts`) regardless of `BleHandoffState` (`AtHome`, `AwayOnline`, `AwayOffline`, `LocalOnly`).
  2. Live measurement (`LiveMeasurementBottomSheet`) is moved into `MetricDetailScreen` (**"Measure Live"** for Heart Rate, SpO2, and Stress/HRV) and removed from `WatchScreen`.
  3. Pull-to-refresh on `Today` and `Logs` always runs Watch BLE sync (`forceOverride = true`) first, followed by Server sync when reachable; manual `Sync Watch Now`, `Force Phone BLE Sync`, and `settings_sync_server_btn` buttons are removed.
  4. The persistent top-bar `StatusPill` and `SyncStatusBottomSheet` are removed from `WatchTopBar`/`WatchAppShell`; sync diagnostics (connection mode, last watch/server sync timestamps, pending count) live in `Settings → Server & Sync`.
- **Rationale:** Users expect direct watch controls and pull-to-refresh to "just work" without mode-switching surprises, while a cleaner top bar reduces visual clutter and keeps `Home Wi-Fi` focused solely on server sync routing.

---

### `AD-015` — Auto-Detect Current Wi-Fi SSID on Display & Pre-Fill Settings Input
- **Date:** 2026-12-06
- **Status:** Accepted
- **Decision:**
  1. Add `WifiSsidProvider.refresh()` / `BleHandoffController.refreshWifiSsid()` (re-reading active network capabilities and re-registering `ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO)` so newly granted location permissions immediately emit the current SSID).
  2. Trigger `AutoDetectWifiEffect` automatically when `ManageHomeWifiSheet` (`SettingsScreen.kt`) or `OnboardingHomeWifiCard` (`OnboardingScreens.kt`) is displayed: if `ACCESS_FINE_LOCATION` is not yet granted, request it at runtime; if granted, refresh the SSID and surface clear localized feedback when device Location is disabled or Wi-Fi is disconnected.
  3. In `ManageHomeWifiSheet`, automatically pre-fill the **Add Wi-Fi SSID** text field with `currentWifiSsid` whenever it is non-null, not already in `homeWifiSsids` (case-insensitive), and the user has not edited the field yet — allowing one-tap confirmation via **Add** without extra detection buttons. If the current SSID is already configured, display `Current Wi-Fi: <SSID> (added)`.
- **Rationale:** Android 10–17 hides `WifiInfo.ssid` behind `ACCESS_FINE_LOCATION` and OS Location Services; requesting permission on display and pre-filling the input eliminates manual SSID typing while keeping manual entry and the automatic LAN probe fallback intact.

---

### `AD-016` — Multi-Profile Directory Sync, MAC-Scoped Telemetry Push & Explicit Null Profile Updates
- **Date:** 2026-12-07
- **Status:** Accepted
- **Decision:**
  1. Cache all `GET /api/v1/users` profiles in Room during onboarding (`OnboardingViewModel.startInitialServerSync`) and foreground server syncs (`SyncCoordinator.refreshProfileDirectory`), preserving any local `PENDING_PUSH` edits and avatar state.
  2. Reconcile stale `SYNCED` `DeviceAssignmentEntity` rows in `SyncCoordinator.upsertAssignedWatches` and filter `battery_readings`, `device_configs`, and `desired_device_configs` pushes in `SyncCoordinator` to the active user's assigned watch MACs so offline BLE data never bleeds across profiles when switching.
  3. Send `PUT /api/v1/users/{userId}` as a `JsonObject` (`WatchApiService.updateUser`) so clearing `birth_year` or `sex` emits explicit `JsonNull` (matching FastAPI's `model_fields_set` semantics) while leaving untouched fields (`slug`, `height_cm`, `is_default`) omitted.
- **Rationale:** `WatchApiClientFactory.json` configures `explicitNulls = false`, which would otherwise omit cleared optional fields from `UserUpdateRequestDto` and leave stale values on the server; scoping device-keyed pending rows to the active profile's assigned MACs prevents cross-profile telemetry attribution bugs.

---

### `AD-017` — Room `v2` Diet Schema (`MIGRATION_1_2`), `client_uuid` Foreign Links & `DietSyncHandler`
- **Date:** 2026-12-07
- **Status:** Accepted
- **Decision:**
  1. Upgrade `WatchDatabase` from `version = 1` to `version = 2` with explicit `MIGRATION_1_2` creating `food_items`, `meal_combos`, `meal_combo_items`, `nutrition_goals`, `meal_entries`, and `water_logs` keyed by `(user_id, client_uuid)` (exporting `2.json` schema).
  2. Link `MealComboItemEntity` (`comboClientUuid`, `foodClientUuid`) and `MealEntryEntity` (`foodClientUuid`) by `clientUuid` rather than server autoincrement IDs so offline creation and edits never require a server round-trip; `core/src/core/sync/mobile.py` resolves `client_uuid` ↔ server integer PKs transparently during push/pull.
  3. Isolate diet sync collection, marking, LWW merging, and `#alcohol` `daily_notes` auto-tagging in `DietSyncHandler` + `DietSyncMappers` to keep `SyncCoordinator` modular.
- **Rationale:** Preserves 100% offline-first CRUD and existing v1 user data across app upgrades while guaranteeing conflict-free convergence with the server's relational SQLAlchemy schema.

---

### `AD-018` — `Logs` 3-Way Toggle (`Diet | Notes | Body`), `WatchRoute.FoodPicker` & Alcohol Auto-Tag Preference
- **Date:** 2026-12-07
- **Status:** Accepted
- **Decision:**
  1. Upgrade `LogsScreen` to a 3-way `[ Diet | Notes | Body ]` segmented toggle (`initialSubTab = LogsSubTab.DIET` in `WatchNavHost`, while keeping `LogsSubTab.DAILY_NOTES` as the default parameter in `LogsScreen` for existing UI test compatibility) and synchronize `< Date >` stepping/selection between `DietTodayViewModel` and `DailyNotesViewModel`.
  2. Host the 4-tab `FoodPickerScreen` (`Smart`, `Combos`, `AI Text`, `Manual`) on a dedicated `WatchRoute.FoodPicker(mealType, initialTab, localDate)` destination rather than a nested modal sheet so keyboard input, search filtering, and back navigation work without colliding with `FloatingNavPill`.
  3. Persist the `dietAutoTagAlcohol` toggle in `PreferencesRepository` (default `true`) alongside `NutritionGoalEntity` so users can control `#alcohol` `daily_notes` auto-tagging from `NutritionGoalsSheet`.
- **Rationale:** Keeps Daily Notes and Body tracking untouched while making Diet the primary 1-tap logging surface inside `Logs`.

---

### `AD-019` — Unified CameraX Diet Scanner, Tiered Barcode Cache & Pure-Kotlin EN/JP Nutrition Label Parser
- **Date:** 2026-12-07
- **Status:** Accepted
- **Decision:**
  1. Host `Barcode` (`UPC-A`/`UPC-E`/`EAN-8`/`EAN-13`/`JAN-13`), `Photo / VLM`, and `Label OCR` on a single `WatchRoute.DietScanner` destination (`DietScannerScreen` + `DietScannerCameraPreview` + `DietScannerConfirmationCard`) using CameraX `1.5.2` (`Preview` + `ImageCapture` + `ImageAnalysis`) and ML Kit (`barcode-scanning:17.3.0`, `text-recognition-japanese:16.0.1` handling both Japanese and Latin scripts).
  2. Resolve barcodes via `BarcodeLookupRepository` (Room `food_items` → `GET /api/v1/diet/barcode/{code}` → Room cache with `SyncState.SYNCED`) and allow 1-tap handoff to `Label OCR` with `pendingBarcode` pre-attached on misses.
  3. Keep `NutritionLabelParser` (English + Japanese `栄養成分表示`, full-width numerals, `食塩相当量 × 393.4` sodium conversion, `kJ → kcal`) and `FrontOfPackMatcher` 100% pure Kotlin under `domain/`, and compress VLM photos via `ImageCompressor` (`<= 1024px` JPEG from in-memory `Bitmap`, stripping EXIF) before calling `POST /api/v1/diet/estimate-photo`.
- **Rationale:** Keeps all label parsing, brand/volume matching, and image dimension logic deterministically unit-testable on the JVM while delivering zero-friction offline barcode and EN/JP label scanning on-device.

---

### `AD-020` — Workout `0x77`/`0x78` Codecs, Room `v3` (`MIGRATION_2_3`) & Modular `WorkoutSyncHandler`
- **Date:** 2026-12-07
- **Status:** Accepted
- **Decision:**
  1. Implement `0x77` app-controlled workout commands and `0x78` big-endian (`u16`/`u24`) live workout telemetry parsers identically in Python (`core/src/core/protocol/workout.py`) and pure Kotlin (`ble/protocol/WorkoutCodecs.kt`, zero `android.*` imports), backed by `FakeWatchSimulator` and shared golden hex vectors.
  2. Upgrade `WatchDatabase` from `version = 2` to `version = 3` (`MIGRATION_2_3`, exporting `3.json`) for the 8 workout tables (`workout_exercises`, `workout_plans`, `workout_plan_items`, `workout_schedule`, `workout_sessions`, `workout_session_items`, `workout_sets`, `workout_hr_samples`), keying user-editable tables by `(user_id, client_uuid)` and scoping `WorkoutHrSampleEntity` by `(user_id, session_client_uuid, measured_ts_utc)` for multi-user `RetentionDao` pruning and `UserMigrationDao.remapLocalUserId`.
  3. Isolate server-side workout mobile push/pull UUID→FK resolution in `core/src/core/sync/mobile_workouts.py` and Android push/pull collection + LWW merging in `WorkoutSyncHandler` + `WorkoutSyncMappers`.
- **Rationale:** Preserves 100% offline-first workout logging and existing `v2` user/diet data across upgrades, keeps `SyncCoordinator` and `mobile.py` modular, and guarantees `RetentionDao` never prunes `PENDING_PUSH` workout sessions, sets, or 5s HR samples.


---

### AD-021: 5th `Workout` Tab, Shared `uuid5` Beginner Catalog, Weekly Schedule & Non-Linear Checklist
- **Date:** 2026-12-07
- **Status:** Accepted
- **Decision:**
  1. Add `WORKOUT` (`WatchRoute.Workout`) as the 5th destination in `FloatingNavPill` (`TODAY · WORKOUT · LOGS · WATCH · SETTINGS`), along with `WatchRoute.WorkoutPlanBuilder` and `WatchRoute.ActiveWorkoutChecklist`.
  2. Bundle `app/src/main/assets/beginner_exercises.json` generated from `core.queries.workouts.BEGINNER_EXERCISE_CATALOG` with identical `uuid5(_SEED_NAMESPACE, "beginner:<name>")` `client_uuid`s, and seed idempotently via `BeginnerExerciseSeeder` on first profile load and via one-tap import in `ExerciseManagerSheet`.
  3. Implement pure-Kotlin `WorkoutScheduleResolver` (`date_override` precedence over `weekly` `day_of_week` `0..6` Mon–Sun, explicit `null` Rest Days) and `ReadinessNudgeEvaluator` (flagging sleep `< 300` min or `restingHr >= mean + 2.0 * stddev` with `>= 7` baseline days).
  4. Persist active workout sessions (`end_ts_utc = null`) and per-item `execution_order` / `status` directly in Room (`WorkoutDao.startSessionWithItems` + `ActiveWorkoutViewModel`) so non-linear execution survives app backgrounding or process death offline.
- **Rationale:** Sharing deterministic `uuid5` `client_uuid`s prevents duplicate starter exercises when syncing between Android and the home server, while Room-backed checklist state guarantees zero lost workout progress offline.

---

### AD-022: Strength Per-Set Execution, `connectedDevice` Workout BLE Service & Tanaka Zone Drift Monitoring
- **Date:** 2026-12-07
- **Status:** Accepted
- **Decision:**
  1. Keep strength volume (`per_hand` `×2`), `Last time` formatting, double-progression hints, Tanaka max HR (`208 - 0.7 × age`, `190` fallback), and `ZoneDriftMonitor` (`30s` debounce + `60s` cooldown) 100% pure Kotlin in `domain/`, matching `core/src/core/queries/workouts.py` 1:1.
  2. Run `0x77`/`0x78` live workout BLE streaming through singleton `WorkoutBleSessionController` + `WorkoutBleForegroundService` (`foregroundServiceType="connectedDevice"`), persisting `WorkoutHrSampleEntity` at `≤ 1 sample / 5s`, granting temporary `BleHandoffController.setActiveWorkoutOverride(true)` priority even on Home Wi-Fi, and guaranteeing `0x77 [4, sportType]` stop inside `NonCancellable`.
  3. Support independent per-set weight/reps/timed-hold editing in `StrengthExecutionScreen` (with `RestTimerController` auto-start and external `https://` `Intent.ACTION_VIEW` demo launch) and Watch/Treadmill/Manual/Estimated calorie override in `CardioExecutionScreen`.
- **Rationale:** Separating pure-Kotlin workout math from Android's `connectedDevice` foreground service keeps all progression, zone-drift, and `0x77`/`0x78` protocol logic deterministically unit-testable on the JVM while guaranteeing screen-off HR continuity on the gym floor.

---

### AD-024: Top-Right Profile Header, Daily-Only `FloatingNavPill` & Watch-in-Settings Consolidation
- **Date:** 2026-12-07
- **Status:** Accepted
- **Decision:**
  1. Update `WatchTopBar` (`StatusPill.kt`) to render the active tab title on the left and a `48.dp` tappable Profile Avatar on the top-right (with an optional low-battery indicator dot) that pushes `WatchRoute.Settings` as a full-screen destination with a `← Settings` top bar (hiding `FloatingNavPill`).
  2. Remove `TopLevelTab.WATCH`, `TopLevelTab.SETTINGS`, `WatchRoute.Watch`, standalone `WatchScreen`, and `WatchPlaceholderScreen`, leaving `FloatingNavPill` exclusively for daily health-tracking tabs (`Today`, `Workout`, `Logs`, with compact width support when `<= 2` tabs).
  3. Merge Watch hardware (`WatchPairedCard` with tappable battery pill → `MetricType.BATTERY` and `Find Watch`, or `WatchEmptyStateCard` + `BlePairingSheet`), `WatchSensorSettingsCard`, and `WatchBatteryAlertsCard` into `SettingsScreen` directly below **Profile** via `WatchSectionCallbacks.kt`, and migrate `WatchBatteryNotifier` (`TAB_SETTINGS`, with `"watch"` fallback in `WatchNavHost`) and `TodayScreen` empty-state CTAs to `WatchRoute.Settings`.
- **Rationale:** Reserves the bottom floating pill for daily tracking while consolidating identity, wearable hardware, and server/app configuration into one coherent hub.

---

### AD-025: Promote `Diet`, `Notes`, and `Body` to Top-Level `FloatingNavPill` Tabs (Remove `Logs`)
- **Date:** 2026-12-07
- **Status:** Accepted
- **Decision:** Replace `WatchRoute.Logs` / `TopLevelTab.LOGS` and the 3-way `LogsScreen` segmented toggle with three direct top-level daily tabs (`WatchRoute.Diet`, `WatchRoute.Notes`, `WatchRoute.Body`) in `FloatingNavPill` (`Today · Workout · Diet · Body · Notes`), backed by standalone `DietScreen`, `NotesScreen`, and `BodyScreen` composables sharing `rememberBleFirstRefreshState` and synchronized date stepping between `Diet` and `Notes`.
- **Rationale:** Eliminates an extra tap on every Diet, Notes, or Body entry while keeping all 5 bottom-pill tabs focused on daily health tracking.

---

### AD-026: Room `v4` Meal Photo Inbox, Unified `Snap / Scan` Smart Cascade & Share Sheet
- **Date:** 2026-12-09
- **Status:** Accepted
- **Decision:**
  1. Upgrade `WatchDatabase` to `version = 4` (`MIGRATION_3_4`, exporting `4.json`) with `PendingMealPhotoEntity`, store `<= 1024px` EXIF-stripped JPEGs in `filesDir/meal_photos/`, extract EXIF `DateTimeOriginal` & GPS (or device last-known GPS for in-app snaps) via `MealPhotoImporter`, and upload JPEGs in `DietSyncHandler.uploadPendingMealPhotoImages` after `mobile/push` (extracting `AvatarSyncHelper.kt` from `SyncCoordinator.kt`).
  2. Streamline `DietQuickActionsRow` to `Snap / Scan` + `1-Tap` (removing `AI Text` from `FoodPickerScreen`), unify `DietScannerScreen` into a Google-Translate-style smart cascade (live barcode + `Snap Photo` + `Gallery` `PickMultipleVisualMedia`: Barcode → Label OCR with *Save to Pending Instead* → Pending Meal with multi-angle `mealGroupUuid`), and register `ACTION_SEND`/`ACTION_SEND_MULTIPLE` (`image/*`) on `MainActivity` with `ShareIntentParser` + `ShareImportSheet`.
  3. Render `PendingMealGroup` rows directly inside `MealSlotCard` with `Pending` badge, `+N` angle count, and GPS `Map` pin, plus `PendingMealDetailSheet` (editable slot/time, Google Maps intent, photo discard) and `LoggedMealDetailSheet` (scrollable photo gallery + discard + macro breakdown).
- **Rationale:** Removes capture friction in the field while preserving offline-first reliability and multi-angle recall for home AI resolution.

---

### AD-027: Per-Profile Open Food Facts Opt-Out Persistence & Direct `HttpOpenFoodFactsClient`
- **Date:** 2026-12-09
- **Status:** Accepted
- **Decision:**
  1. Persist Open Food Facts opt-outs per profile in `PreferencesRepository` (`open_food_facts_disabled_user_ids` `stringSetPreferencesKey`), so every profile defaults to enabled (`true`) without requiring a Room schema bump, and migrate opt-out state via `migrateOpenFoodFactsPreference(OFFLINE_USER_ID, targetUserId)` in `SettingsViewModel` and `OnboardingViewModel`.
  2. Implement `OpenFoodFactsClient` / `HttpOpenFoodFactsClient` using OkHttp (`6s` connect/read timeouts, `WatchCompanion/<versionName> (Android)` `User-Agent`) and `kotlinx.serialization.json` (`JsonObject` nutriment extraction with serving → 100g, kJ → kcal, and salt → sodium fallbacks), wired into `DefaultAppContainer`.
- **Rationale:** Storing opt-out IDs in DataStore keeps per-profile preferences lightweight and independent of server sync, while isolating Open Food Facts v2 HTTP parsing behind `OpenFoodFactsClient` enables deterministic `MockWebServer` testing and clean injection into `BarcodeLookupRepository` in Story 18.2.

---

### AD-028: LAN/VPN-Gated Parallel `1 > 2 > 3` Barcode Arbitration & Per-Profile Settings Toggle
- **Date:** 2026-12-09
- **Status:** Accepted
- **Decision:**
  1. Gate Tier 2 (`GET /api/v1/diet/barcode/{code}`) in `BarcodeLookupRepository` on `BleHandoffController.handoffState` (`AtHome` or `AwayOnline`), skipping Tier 2 with zero server-probe delay when `AwayOffline` or `LocalOnly`.
  2. On LAN or VPN, execute Tier 2 and Tier 3 (`OpenFoodFactsClient.lookupProduct`) concurrently via `coroutineScope`, cancelling Tier 3 on a Tier 2 hit (`SyncState.SYNCED`) and falling back to Tier 3 (`source = "open_food_facts"`, `SyncState.PENDING_PUSH`) on Tier 2 miss/503/error.
  3. Expose the per-profile **Open Food Facts Lookup** `Switch` in `SettingsScreen` (`SettingsViewModel.setOpenFoodFactsEnabled`) and update `diet_scanner_barcode_off_disabled` for per-profile opt-out feedback with 1-tap Label OCR handoff.
- **Rationale:** Eliminates home-server probe latency when away without VPN while preserving server-cache priority (`1 > 2 > 3`) at home and seamless `PENDING_PUSH` syncback of mobile lookups.

---

### AD-029: Renpho `R-Y002` Zero-Pairing Smart Tape Measure (`WatchDatabase` v7, `TapeRulerDial` & `WatchRoute.TapeCapture`)
- **Date:** 2026-12-18
- **Status:** Accepted
- **Decision:** Implement `RenphoTapeCodecs.kt` in pure Kotlin (`55 AA` framing, `0x14` burst edge-trigger `TapeLiveDebouncer`, `0x10` part switch, `0x17`/`0x96` offline records, single-bit `0x93` LED jump for standard parts `1..12` only), zero-pairing `RenphoTapeBleClient`, Room `v7` (`MIGRATION_6_7` + `7.json`) with `BodyMeasurementSessionEntity` / `BodyMeasurementEntity` / `BodyTapeCustomPartEntity` / `BodyTapePresetEntity` and `BodyMeasurementSyncHandler`, `Settings → Smart Tape Measure`, circular Sky `+` FAB Speed Dial + 2-column `BodyMeasurementsCard` + `TapeDetailModalSheet` + `TapeSessionDetailSheet` in `BodyLogsContent.kt`, and `WatchRoute.TapeCapture` with shared `TapeRulerDial`.
- **Rationale:** Upgrades cleanly on top of Epic 2's Room `v6` while keeping all BLE protocol logic 100% JVM-testable via `FakeTapeSimulator` and preserving offline-first LWW + tombstone sync.
