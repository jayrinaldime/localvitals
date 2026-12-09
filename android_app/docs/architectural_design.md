# Architectural Design: Android Mobile Companion App (`android_app/`)

> **Status:** Approved Design (Ready for Implementation)  
> **Date:** 2026-12-04  
> **PRD:** [`android_app/prd.md`](./prd.md)  
> **Tech Stack:** [`android_app/tech_stack.md`](./tech_stack.md)  
> **Coding & Testing Guidelines:** [`android_app/coding_and_testing_guidelines.md`](./coding_and_testing_guidelines.md)  
> **Decision:** `D-020`, `D-021` ([`decisions.md`](../../decisions.md))  

---

## 1. High-Level System Topology

```mermaid
flowchart TD
    WATCH(("HK13_XXXX Watch<br/>BLE GATT"))

    subgraph PHONE["Android App (android_app/)"]
        UI["Jetpack Compose UI<br/>Today · Workout · Diet · Body · Notes<br/>+ Top-Right Profile → Settings"]
        BLE["Android BLE Engine<br/>16B + 0xBC BigData · Live 0x69"]
        HANDOFF["Network & Home-WiFi Monitor<br/>ConnectivityManager + LAN Probe"]
        SYNC_M["Mobile Sync Coordinator<br/>Foreground Coroutine + Outbox/Cursor"]
        ROOM[("Room SQLite DB<br/>Offline-First Cache + Pending Queue")]
    end

    subgraph HOME["Self-Hosted Linux Server"]
        SYNC_S["sync_server<br/>Home BlueZ BLE + HA MQTT"]
        WEB["web_dashboard (FastAPI)<br/>/api/v1/sync/mobile/{push,pull}"]
        DB[("Shared SQLite / RDBMS<br/>core/ v2+ Schema")]
    end

    UI <--> ROOM
    BLE <--> ROOM
    SYNC_M <--> ROOM
    HANDOFF -->|"Away: Enable Phone BLE"| BLE
    HANDOFF -->|"Home: Pause Phone BLE"| BLE
    HANDOFF -->|"LAN or VPN Reachable"| SYNC_M

    BLE <-. "Away from Home" .-> WATCH
    SYNC_S <-. "At Home" .-> WATCH
    SYNC_M <-->|"HTTPS/HTTP + Bearer Token"| WEB
    WEB <--> DB
    SYNC_S <--> DB
```

---

## 2. Backend Changes (`core/` + `web_dashboard/`)

To support conflict-safe bidirectional sync without breaking existing web/CLI/skill clients, we add minimal, backward-compatible sync metadata to `core/` and two mobile sync endpoints to `web_dashboard/`.

### 2.1 Additive Schema Extensions (`core/src/core/db/models.py`)
Additive columns auto-applied on existing `v2` databases (keeping `ensure_schema_v2` idempotent and non-destructive):
- **`body_weight_logs` & `body_height_logs`:**
  - `client_uuid: String(36)` (unique per user, backfilled with UUIDv4 for existing rows)
  - `deleted_utc: Integer | None` (nullable soft-delete tombstone; normal read queries filter `deleted_utc IS NULL`)
- **`daily_notes`:**
  - `deleted_utc: Integer | None` (nullable tombstone; natural key remains `(user_id, local_date)`)
- **`desired_device_configs`:**
  - `deleted_utc: Integer | None` (nullable tombstone; natural key remains `(device_mac, config_key)`)
- **`mobile_sync_clients` (new lightweight table):**
  - Tracks registered mobile clients (`client_id`, `user_id`, `device_label`, `last_push_utc`, `last_pull_utc`, `app_version`) for observability in `/device` or sync diagnostics.

### 2.2 Bidirectional Mobile Sync API (`web_dashboard/backend/src/web_dashboard/routers/mobile_sync.py`)

Authenticated via the existing `WATCH_API_TOKEN` Bearer middleware (`D-014`). All endpoints are user-scoped (`user` query param / slug or `user_id`).

1. **`POST /api/v1/sync/mobile/push`**
   - Accepts a versioned batch payload (`schema_version: 1`, `client_id`) scoped by the `?user=<slug|id>` query parameter:
     - `daily_notes[]`: upsert with LWW + **field-level merge**:
       - If server row is newer on the exact same field, server wins; if a field is non-null on only one side (e.g., web set `actual_sleep_start`/`actual_sleep_end` and phone set `tags_json`/`notes`), both are preserved.
       - If `deleted_utc` is newer than the other side's `updated_utc`, tombstone wins.
     - `body_weight_logs[]`, `body_height_logs[]`: upsert keyed by `(user_id, client_uuid)` using `updated_utc` LWW + `deleted_utc` tombstone; re-syncs `users.height_cm` when height logs change.
     - `desired_device_configs[]`: upsert keyed by `(device_mac, config_key)` using `updated_utc` LWW.
     - `telemetry` (optional, from away-from-home Android BLE syncs): `heart_rate_5m`, `activity_15m`, `daily_activity_summary`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `sleep_sessions`, `sleep_segments`, `point_measurements`, `battery_readings`, `device_configs`.
       - Written via existing `WatchRepository` idempotent natural-key upserts.
       - Automatically triggers `core.analytics.energy_score` recomputation for affected `local_date` values.
   - Returns `{ server_utc, accepted_counts, conflicts_resolved, sync_version }`.

2. **`GET /api/v1/sync/mobile/pull`**
   - Query params: `user` (slug), `since_utc` (integer cursor, `0` for initial full sync), `retention_days` (default `30`, allowed `30 | 90 | 180 | 365 | 730 | 1095`).
   - Returns:
     - `server_utc`, `sync_version`
     - `profile` (`User` metadata + active `device_assignments` + `devices`)
     - Delta changes since `since_utc` (including tombstones `deleted_utc IS NOT NULL`):
       - `daily_notes[]`, `body_weight_logs[]`, `body_height_logs[]`, `desired_device_configs[]`, `device_configs[]`
     - Telemetry & summaries within `retention_days` (and modified/added since `since_utc` where applicable, or bounded date-range sync for initial pull):
       - Daily rollup summaries (`query_daily_rollups`)
       - `energy_scores_5m`
       - Intraday watch telemetry (`heart_rate_5m`, `activity_15m`, `sleep_sessions`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `battery_readings`)
   - Supports date-window pagination (`page_days`, `cursor`, `has_more`, `next_cursor`) for large multi-year initial pulls (`1Y`–`3Y`) so mobile memory stays bounded.

---

## 3. Android Application Architecture (`android_app/`)

### 3.1 Gradle & Module Layout

```text
android_app/
├── Dockerfile.builder              # Reproducible JDK 21 + Android SDK 37 + Build Tools image
├── gradlew / gradlew.bat
├── gradle/libs.versions.toml       # Version catalog (Kotlin, Compose BOM, Room, Retrofit/OkHttp, Coroutines)
├── settings.gradle.kts
├── build.gradle.kts
├── prd.md
├── architectural_design.md
├── tech_stack.md
├── coding_and_testing_guidelines.md
├── ui_design.md
└── app/
    ├── build.gradle.kts            # minSdk 35, compileSdk 37, targetSdk 37, Room KSP, Compose, JUnit5/Robolectric
    └── src/
        ├── main/java/com/watchcompanion/app/
        │   ├── MainActivity.kt
        │   ├── WatchCompanionApp.kt
        │   ├── data/
        │   │   ├── local/          # Room Database, DAOs, Entities (mirroring core/ + sync flags)
        │   │   ├── prefs/          # DataStore (URLs, SSID, retention, profile) + Android Keystore AES-GCM (token)
        │   │   ├── remote/         # Retrofit/OkHttp + Kotlinx Serialization API client
        │   │   └── sync/           # Bidirectional SyncCoordinator, LWW merger, RetentionPruner (foreground-triggered)
        │   ├── ble/
        │   │   ├── protocol/       # Kotlin port of core/protocol (16B framing, CRC-16, 0xBC BigData, parsers)
        │   │   ├── transport/      # Android BluetoothGatt coroutine state machine (connect, MTU, CCCD, chunking)
        │   │   ├── WatchBleManager.kt  # Incremental sync, Find Device, Configs, Live 0x69/0x6A
        │   │   └── BleHandoffController.kt  # Home Wi-Fi / LAN reachability -> Home vs Away BLE ownership
        │   ├── notifications/      # Pure-Kotlin LowBatteryAlertEvaluator + WatchBatteryNotifier
        │   ├── domain/             # Clean use-cases & UI models
        │   └── ui/
        │       ├── navigation/     # Bottom pill (Today, Workout, Diet, Body, Notes) + Settings push route
        │       ├── today/          # Pinned WatchDateHeader, Daily KPIs, uniform 2x2 vitals, pull-to-refresh
        │       ├── detail/         # Interactive scrub charts, date switching, Measure Live, Battery history
        │       ├── logs/           # Daily Notes + Body Weight/Height screens
        │       ├── watch/          # Unified Watch card, Find Device, Sensor Settings, Battery Alerts
        │       └── settings/       # Server URLs, Sync Diagnostics, Profile, Home Wi-Fi, Retention
        └── test/                   # Pure JVM unit tests (BLE protocol parsers, CRC-16, sync merge, handoff)
```

### 3.2 Local Room Database & Sync State Machine
- **Room Schema (`v4`, `MIGRATION_1_2` + `MIGRATION_2_3` + `MIGRATION_3_4`):** Mirrors `core/` telemetry, profile, `daily_notes`, `body_{weight,height}_logs`, `desired_device_configs`, 7 diet tables (`food_items`, `meal_combos`, `meal_combo_items`, `nutrition_goals`, `meal_entries`, `water_logs`, `pending_meal_photos`), and 8 workout tables (`workout_exercises`, `workout_plans`, `workout_plan_items`, `workout_schedule`, `workout_sessions`, `workout_session_items`, `workout_sets`, `workout_hr_samples`).
- **Meal Photo Storage & Bidirectional Sync (`AD-026`):** Meal photos are stored as `<= 1024px` EXIF-stripped JPEGs in private internal storage (`context.filesDir/meal_photos/<clientUuid>.jpg`), uploaded via `POST /api/v1/diet/pending-photos/{clientUuid}/image` in `DietSyncHandler.uploadPendingMealPhotoImages` right after `mobile/push`, and downloaded when missing locally via `GET /api/v1/diet/pending-photos/{clientUuid}/image` in `DietSyncHandler.downloadMissingMealPhotoImages` right after `mobile/pull` (covering fresh installs, profile switches, and photos uploaded from other clients/web). Remote delete tombstones delete the local JPEG on pull.
- **Shared Tab Date (`AppContainer.sharedSelectedDate`):** A single `MutableStateFlow<LocalDate>` in `AppContainer` is shared across `TodayViewModel`, `DietTodayViewModel`, `DailyNotesViewModel`, and `WorkoutHomeViewModel` so changing the date in any tab persists when switching tabs.
- Every user-editable Room entity (`DailyNoteEntity`, `BodyWeightEntity`, `BodyHeightEntity`, `DesiredConfigEntity`, diet entities, workout entities) stores:
  - `clientUuid: String` (for log tables) / natural key (for singleton tables)
  - `updatedUtc: Long`
  - `deletedUtc: Long?`
  - `syncState: String` (`PENDING_PUSH` | `SYNCED`)
- Every write from the Android UI:
  1. Writes immediately to Room with `syncState = PENDING_PUSH` and `updatedUtc = nowUtc()`.
  2. UI updates instantaneously via Room `Flow<T>`.
  3. Triggers a non-blocking foreground sync (`SyncCoordinator.triggerForegroundSync()` on `applicationScope`) when the app is open and the server is reachable; if offline, rows remain safely queued in Room as `PENDING_PUSH` until the next foreground sync (app open/resume, pull-to-refresh, or manual Sync tap — no background sync jobs in MVP v1 per `AD-005`).
- **Retention Pruning:** After every successful pull, `RetentionPruner` deletes local **synced** intraday telemetry older than `today - retentionDays` (configured `30 | 90 | 180 | 365 | 730 | 1095`), while never deleting rows with `syncState = PENDING_PUSH`.
- **Profile Avatar Storage & Sync:** Profile pictures are stored as **256×256 EXIF-stripped WebP files** in private internal storage (`context.filesDir/avatars/user_<id>.webp`, ~10–25 KB each—never as SQLite BLOBs and never in `cacheDir` so they stay available 100% offline). Room stores only `localAvatarPath`, `avatarUpdatedUtc`, and `avatarSyncState` (`SYNCED` | `PENDING_UPLOAD` | `PENDING_DELETE`). Sync compares `avatar_updated_utc` from `GET /api/v1/sync/mobile/pull` (`profile.avatar_updated_utc`) or `GET /api/v1/users` to pull newer avatars via `GET /api/v1/users/{id}/avatar`, and pushes local changes picked via Android's permissionless **Photo Picker** using `PUT`/`DELETE /api/v1/users/{id}/avatar`.
- **Multi-Profile Directory Sync & Hardware Scoping (`AD-016`):** Both `OnboardingViewModel.startInitialServerSync()` and `SyncCoordinator` (`ProfileDirectorySync`) cache all server profiles from `GET /api/v1/users` in Room while preserving unsynced local `PENDING_PUSH` profile edits. `SyncCoordinator.upsertAssignedWatches()` reconciles stale `SYNCED` `DeviceAssignmentEntity` rows, and `collectPendingTelemetryByMac()` / `desired_device_configs` pushes are scoped to the active user's assigned watch MACs so offline BLE data never bleeds across profiles. Clearing `birth_year` or `sex` serializes explicit `JsonNull` in `PUT /api/v1/users/{userId}` to match FastAPI's `model_fields_set` semantics.

### 3.3 Home Wi-Fi & Server Reachability Handoff (`BleHandoffController`)

| Condition | Home Presence | Phone BLE Ownership | Server Sync |
| --- | --- | --- | --- |
| Connected to configured Home Wi-Fi SSID **or** Local LAN URL responds to `/api/v1/version` | **At Home** | **Paused** (`sync_server` owns `HK13_XXXX`) | Active via Local LAN URL |
| Not on Home Wi-Fi + Optional Remote/VPN URL responds | **Away (Online)** | **Active** (phone syncs `HK13_XXXX`) | Active via Remote/VPN URL |
| Not on Home Wi-Fi + No server URL responds | **Away (Offline)** | **Active** (phone syncs `HK13_XXXX`) | Queued locally in Room |

- *Permission & API 35+ SSID Fallback:* Reading Wi-Fi SSID on Android 15–17 uses `ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO)` (`WifiManager.connectionInfo` is deprecated) and requires `ACCESS_FINE_LOCATION` (plus the OS Location toggle enabled). Returned SSIDs are stripped of surrounding quotes (`"MyHomeWiFi"` → `MyHomeWiFi`). Opening `ManageHomeWifiSheet` or `OnboardingHomeWifiCard` automatically requests `ACCESS_FINE_LOCATION` if not yet granted, calls `BleHandoffController.refreshWifiSsid()`, and pre-fills the Settings SSID input when the detected Wi-Fi is not yet added (`AD-015`); if location permission/toggle is off or Android returns `"<unknown ssid>"`, `BleHandoffController` falls back gracefully to probing the **Local LAN URL** (with a short `1.5s` timeout) to detect home presence.
- *Always-Available Watch Controls & Unified Pull-to-Refresh (`AD-014`, `AD-024`):* Watch BLE controls (`Find Watch`, `Sensor Settings`, `Battery Alerts` in `SettingsScreen`, and in-detail `Measure Live`) are always available regardless of Home/Away state, and pull-to-refresh on `Today`, `Diet`, `Body`, and `Notes` runs Watch BLE sync (`forceOverride = true`) first, followed by Server sync when reachable. During active workouts, `WorkoutBleForegroundService` (`connectedDevice`) temporarily overrides `BleHandoffController` to stream `0x77`/`0x78` live HR (`AD-022`).

### 3.4 Direct Android BLE Protocol Implementation
- Clean Kotlin port of `core/src/core/protocol/` verified directly against `docs/bluetooth_spec.md` and shared golden hex test vectors from `core/tests/`:
  - 16-byte fixed frame checksum (`sum(bytes[0..14]) & 0xFF`) + error bit (`cmd | 0x80`).
  - `0xBC` BigData framing with CRC-16/MODBUS reassembly across GATT MTU chunks.
  - Serialized GATT operation queue (Android `BluetoothGatt` only permits one in-flight GATT operation at a time; wrapping callbacks in a `Mutex`-guarded `CompletableDeferred` queue eliminates silent drops).
  - Hardened connection timeout (`20s` + 1 retry, matching `D-012`) and clean `0x6A` stop on live-measurement screen exit or disconnect.

---

## 4. Home Server Android Build Environment & CI/CD

### 4.1 Dockerized Android Builder (`android_app/Dockerfile.builder`)
- Base image: Eclipse Temurin **JDK 21** (`eclipse-temurin:21-jdk-jammy`) + Android SDK Command-Line Tools (`platforms;android-37.0`, `build-tools;37.0.0`, `platform-tools`).
- Runs on the self-hosted Linux server with a persistent Docker named volume (`watch-android-gradle-cache`) mounted into the build container (SDK is baked into the builder image)—keeping the Linux host OS clean (`AGENTS.md` Rule 5) while making incremental Gradle builds fast.

### 4.2 Path-Filtered GitHub Actions Workflows
1. **Update `.github/workflows/deploy.yml`:**
   - Add `paths:` filter (`core/**`, `cli/**`, `web_dashboard/**`, `sync_server/**`, `docker-compose.yml`, `pyproject.toml`, `uv.lock`) so `android_app/**` commits never rebuild or restart the home server containers.
2. **Add `.github/workflows/docker-publish.yml`:**
   - Triggers on `push` to `main` (server/web paths) and `v*` tags; builds and pushes `web-dashboard` and `sync-server` images to **GitHub Container Registry (`ghcr.io/<owner>/<repo>-{web-dashboard,sync-server}`)** tagged with `latest`, `sha-<shortsha>`, and `v*` using built-in `GITHUB_TOKEN`.
3. **Add `.github/workflows/android.yml`:**
   - Triggers on `push` to `main` (`android_app/**`), `android-v*` tags, PRs, and `workflow_dispatch`.
   - Runs on `[self-hosted, linux, x64]` inside `Dockerfile.builder`:
     1. `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug`
     2. Build **Signed Release APK** (`assembleRelease`) when signing secrets are present, else **Debug APK** (`assembleDebug`).
     3. Publish `watch-companion.apk` to **GitHub Releases** — full release on `android-v*` tags and rolling `android-latest` pre-release on `main` pushes — for zero-account automatic OTA updates via **Obtainium** (plus GitHub Actions artifact).
   - **Versioning & Open-Source Attribution:** `app/build.gradle.kts` accepts CI-injected `APP_VERSION_CODE` (monotonic integer for Android/Obtainium upgrades) and `APP_VERSION_NAME` (e.g., `1.0.0` on `android-v1.0.0` tags, `1.0.0-dev+<shortsha>` on rolling `android-latest` builds), exposed via `BuildConfig` in `Settings → Theme & About` and Android App Info. The **`AboutLibraries`** Gradle plugin automatically collects all third-party dependency licenses at build time into an offline **Open-Source Licenses** screen.
   - **Secrets hygiene (`AGENTS.md` Rule 7):** `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` live exclusively in GitHub Secrets.

### 4.3 Release, Obtainium & Future iOS Compatibility
- **Android OTA via Obtainium:** Obtainium watches GitHub Releases for `watch-companion.apk`. Keeping GitHub Releases strictly for Android (`android-v*` / `android-latest`) avoids any "no APK in latest release" noise; if server `v*` GitHub Releases are ever added later, configure Obtainium's release regex filter to `^android-` (or enable fallback to older releases).
- **Server Docker Images (`ghcr.io`):** Server `v*` tags and `main` server/web pushes publish directly to **GitHub Packages** (`ghcr.io/<owner>/<repo>-web-dashboard` and `ghcr.io/<owner>/<repo>-sync-server`) using `GITHUB_TOKEN`. On first publish, flip package visibility to Public in GitHub Package Settings if friends/other hosts should `docker pull` without authentication.
- **Future iOS Companion (`ios_app/`):** Because `/api/v1/sync/mobile/{push,pull}` is platform-agnostic JSON with per-device `client_id`, `client_uuid`, and tombstones—and `devices.os_ble_address` already supports CoreBluetooth UUIDs—a future Swift/SwiftUI iOS app can sync the same user profile alongside Android and `web_dashboard` with zero backend rework. It would add a path-filtered `.github/workflows/ios.yml` (`ios_app/**`, `ios-v*` tags, `macos-latest` runner) distributing via **TestFlight** or **AltStore / SideStore**.

---

## 5. Phased Implementation Plan

| Phase | Status | Scope | Verification Gate |
| --- | --- | --- | --- |
| **Phase 1: Backend Sync API & CI/CD Foundation** | **Done** (`main`) | Additive `client_uuid` / `deleted_utc` columns in `core/`, `POST /api/v1/sync/mobile/push` & `GET /api/v1/sync/mobile/pull` in `web_dashboard/`, path-filter `deploy.yml`, `docker-publish.yml` (GHCR), `android_app/Dockerfile.builder`, and `android.yml` (Obtainium GitHub Releases) | `uv run pytest` (79 passed), `ruff`, `black`, `mypy` |
| **Phase 2: Android App Shell, Room DB & Offline Sync** | **Done** (`main`) | Gradle project scaffold, Compose navigation (Today / Logs / Watch / Settings), Room entities & DAOs, Settings & Encrypted token storage, foreground `SyncCoordinator` + `RetentionPruner`, full offline Notes & Body Weight/Height CRUD | JVM & Robolectric unit/UI tests + `ktlintCheck`, `detekt`, `lintDebug` |
| **Phase 3: Android BLE Stack (`HK13_XXXX`) & Home Wi-Fi Handoff** | **Done** (`main`) | Kotlin port of 16B/`0xBC` protocol + golden hex tests, `BluetoothGatt` transport, incremental watch sync → Room → Server push, Find Device, Live `0x69`/`0x6A`, Watch Sensor Settings, `BleHandoffController` | Protocol golden tests (`core/tests/` vectors) + `FakeWatchSimulator` E2E + live `HK13_XXXX` |
| **Phase 4: Polish & Release v1.0** | **Done** (`main`) | Today dashboard charts/KPIs, 7 Level-2 metric detail screens, offline error/retry UX, signed `android-v1.0.0` release on GitHub Releases (Obtainium), `roadmap/` & `notes.md` updated | `ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` (129/129 passed) + Pixel 8a UAT |
| **Phase 5: UI Polish, Watch Controls & Battery** | **Done** (`main`) | Shared `WatchDateHeader`, uniform 2×2 vitals grid, always-available Watch controls, in-detail `Measure Live`, configurable low-battery alerts, `MetricType.BATTERY` chart (Epic 7) | Automated JVM/UI tests + `ktlintCheck`, `detekt`, `lintDebug` |
| **Phase 6: Diet & Calorie Tracking** | **Done** (`main`) | Room `v2` 6-table diet schema, `DietSyncHandler`, goal modes & Weekly Adaptive TDEE, Smart Picker, CameraX Barcode + EN/JP OCR + VLM, Web `/diet`, `watch-health` & `watchctl diet` (Epics 8–11) | Backend `pytest`/`mypy` + Android `182/182` JVM/UI tests |
| **Phase 7: Gym & Workout Tracking** | **Done** (`main`) | `0x77`/`0x78` codecs, Room `v3` 8-table workout schema, `WorkoutSyncHandler`, `Workout` tab (`WatchDateHeader`, split schedule, checklist), strength progression, cardio live HR foreground service, Web `/workouts`, `watch-health` AI planner (Epics 12–15) | Backend `pytest`/`mypy` + Android `204/204` JVM/UI tests |
| **Phase 8: Navigation & Watch-in-Settings** | **Done** (`main`) | Top-right Profile Avatar → full-screen `SettingsScreen` (with Watch hardware/settings), 5-tab `FloatingNavPill` (`Today · Workout · Diet · Body · Notes`), `WatchDateHeader` on `WorkoutHomeScreen` (Epic 16) | `ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug` + Pixel 8a install |
| **Phase 9: Unified `Snap / Scan` & Meal Photo Inbox** | **Done** (`feature/diet_photomode`) | `pending_meal_photos` ORM + JPEG upload/serve/resolve API, Room `v4` (`MIGRATION_3_4`) + EXIF/GPS importer, unified `Snap / Scan` smart cascade (`Gallery` + multi-angle `mealGroupUuid`), Share Sheet (`ShareImportSheet`), in-slot pending meals & detail gallery, Web `/diet` photo viewer, `watch-health` `diet pending` workflow (Epic 17) | Backend `99/99` pytest, Frontend `15/15` Vitest/Biome/build, Android `213/213` tests + `ktlintCheck`/`detekt`/`lintDebug`/`assembleDebug` |
| **Phase 10: Direct Mobile Open Food Facts Lookup** | **Done** (`Epic 18`) | Per-profile `openFoodFactsDisabledUserIds` DataStore opt-out (`-1L` migration), `HttpOpenFoodFactsClient` (`/api/v2/product/{code}.json`), LAN/VPN-gated parallel `1 > 2 > 3` `BarcodeLookupRepository` (`SyncState.PENDING_PUSH` on Tier 3 hits), and Settings toggle + scanner opt-out UX | `ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug` (`AD-027`, `AD-028`) |
