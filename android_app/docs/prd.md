# Product Requirements Document: Android Mobile Companion App (`android_app/`)

> **Status:** Approved Design (Ready for Implementation)  
> **Date:** 2026-12-04  
> **Decision:** `D-020` ([`decisions.md`](../../decisions.md))  
> **Protocol Spec:** [`docs/bluetooth_spec.md`](../../docs/bluetooth_spec.md)  
> **Platform Architecture:** [`architectural_design.md`](../architectural_design.md)  
> **Visual & UI Design:** [`ui_design.md`](./ui_design.md)  

---

## 1. Purpose & Product Vision

The **Android Mobile Companion App (`android_app/`)** is the primary daily-driver mobile client for the local-first `HK13_XXXX` personal health platform.

While `web_dashboard/` serves as the desktop analytics hub and `sync_server/` handles always-on home BLE syncing, a user carries their phone everywhere—at the gym, at meals, traveling, and away from their home network. Building the **offline-first Android app + bidirectional server sync foundation first** guarantees that every future domain (Gym Workouts, Diet/Calories, Blood Pressure, Body Circumferences, Reminders) can be logged anywhere with zero connectivity and seamlessly synchronized with the home server.

### Core Principles
1. **Offline-First:** Every daily logging flow (notes, sleep ground-truth, body weight/height, and future workouts/diet/BP) and recent health history browsing must work with zero network connectivity.
2. **Bidirectional Server Sync:** Users edit data on both Android (on the go) and `web_dashboard` (on desktop/Mac). Changes must sync reliably in both directions without integer ID collisions or silent data loss.
3. **Zero Cloud Lock-In & Zero Telemetry:** No third-party analytics, no external cloud accounts, no fabricated metrics (same strict privacy principles as [`prd.md`](../prd.md)).
4. **Seamless Home/Away BLE Handoff:** At home, `sync_server` owns `HK13_XXXX` BLE; away from home, the Android app owns `HK13_XXXX` BLE.

---

## 2. Target Platform & Technical Stack

- **Platform:** Android (`minSdk = 35` / Android 15+, `compileSdk = 37`, `targetSdk = 37` / Android 17).
- **Stack:** Native **Kotlin** + **Jetpack Compose (Material 3)** + **Room (SQLite)** + **Kotlin Coroutines / Flow** (foreground-triggered sync only in MVP v1; see `AD-005`).
- **Repository:** Monorepo subproject at `android_app/` with path-filtered GitHub Actions CI/CD so web/server commits never trigger Android builds and Android commits never trigger server deploys.
- **Distribution & CI/CD:** Dockerized Android SDK + JDK 21 builder on the self-hosted Linux server, automated via GitHub Actions, publishing APKs to **GitHub Releases** for automatic OTA updates via **Obtainium** (plus GitHub Actions artifacts). Server Docker images (`web-dashboard` & `sync-server`) are also published to **GitHub Container Registry (`ghcr.io`)**.

---

## 3. MVP v1 Scope

MVP v1 delivers the complete offline-first mobile foundation, bidirectional sync for all currently implemented server domains, and direct away-from-home `HK13_XXXX` BLE support.

### 3.1 Server Connection & Multi-User Profiles
- Configure:
  - **Local Home Server URL** (LAN `web_dashboard` endpoint, e.g., `http://192.0.2.10:8765`)
  - **Optional Remote / VPN Server URL** (e.g., private VPN endpoint) with automatic fallback when LAN is unreachable
  - **Optional Bearer API Token** (`WATCH_API_TOKEN`) stored encrypted via Android Keystore (AES-GCM) + DataStore
  - **Home Wi-Fi SSID(s)** used to determine physical home presence for server sync routing (auto-detected on display with runtime `ACCESS_FINE_LOCATION` prompt when needed, or entered manually)
- Fetch available user profiles (`GET /api/v1/users`) and select the active profile (honoring `unit_system` `metric`/`imperial`, `timezone`, and assigned watches).

### 3.2 Offline-First Bidirectional Sync (Phone ↔ Server)
- **User-Editable Domains (Two-Way Sync):**
  - `daily_notes` (bedtime/wake ground-truth, sleep quality, naps, tags, notes)
  - `body_weight_logs` (dated weight, optional body fat %, notes)
  - `body_height_logs` (dated height, notes)
  - `desired_device_configs` (desired watch sensor settings)
- **Watch Telemetry (Two-Way Sync):**
  - **Phone → Server:** Upload away-from-home watch syncs (`heart_rate_5m`, `activity_15m`, `daily_activity_summary`, `spo2_hourly`, `stress_30m`, `hrv_30m`, `sleep_sessions`, `sleep_segments`, `point_measurements`, `battery_readings`, `device_configs`). Server merges idempotently via natural composite keys and recomputes `energy_scores_5m`.
  - **Server → Phone:** Pull recent watch telemetry, `energy_scores_5m`, and daily summary rollups for offline viewing.
- **Conflict Resolution:**
  - Every mutable record carries a **client-generated UUID (`client_uuid`)**, `updated_utc`, and nullable `deleted_utc` tombstone so offline creates/deletes never collide.
  - **Last-Write-Wins (LWW)** by `updated_utc`, with **non-destructive field-level merge** for `daily_notes` (e.g., sleep timestamps edited on web + tags/notes edited on phone merge cleanly).
- **Configurable Offline Retention Window:**
  - User-configurable in App Settings: **1 month (default)**, **3 months**, **6 months**, **1 year**, **2 years**, or **3 years**.
  - High-resolution intraday telemetry older than the chosen window is pruned locally after sync; unsynced local mutations are **never** pruned.

### 3.3 Direct Android BLE (`HK13_XXXX`, Away from Home)
- Implement verified GATT protocol ([`docs/bluetooth_spec.md`](../../docs/bluetooth_spec.md)):
  - Primary 16-byte command service (`6e40fff0...`) and `0xBC` BigData service (`de5bf728...`)
  - Incremental history sync: HR (`0x15`), Sleep & Naps (`0x27` / `0x44`), 15-min Activity (`0x43`) & Daily Totals (`0x48`), Hourly/Manual SpO2 (`0x2A` / `0x49`), 30-min Stress (`0x37`), 30-min HRV (`0x39`), Battery (`0x03`), Device Info (`0x180A`, `0x3C`)
  - Watch controls: Time Sync (`0x01`), Find Device / Vibrate (`0x50` / `0x72`), Sensor Config Read/Write (`0x16`, `0x2C`, `0x36`, `0x38`)
  - Live on-demand measurements (`0x69` / `0x6A`): Heart Rate, SpO2, Stress, HRV
- **Home Wi-Fi & Seamless Sync:**
  - `BleHandoffController` detects Home LAN vs. Remote/VPN vs. Offline to route **server sync** automatically (`ON_RESUME`, post-write, and pull-to-refresh).
  - Pull-to-refresh on `Today`, `Diet`, `Body`, and `Notes` always runs **Watch BLE sync first** when a watch is paired, followed by **Server sync** when reachable, regardless of Home vs. Away state (`AD-014`). No periodic background BLE or server sync daemons run (`AD-005`), except the user-initiated `connectedDevice` foreground service during active `0x77`/`0x78` cardio/strength workouts (`AD-022`).

### 3.4 Mobile UI Screens (Epics 1–16 Complete)
- **Top-Level Navigation (`FloatingNavPill` + Top-Right Profile Header, `AD-024`, `AD-025`):**
  - 5 daily-use tabs in the frosted `FloatingNavPill`: **`Today · Workout · Diet · Body · Notes`**.
  - Tapping the **Profile Avatar** (with optional low-battery dot) in the top-right of `WatchTopBar` pushes **Settings** as a full-screen destination (`← Settings`, hiding `FloatingNavPill`).
1. **Today Dashboard:** Pinned shared date header (`WatchDateHeader`), daily KPIs (Energy Score, Sleep, uniform 2×2 vitals grid for Resting HR, Steps, SpO2, HRV/Stress), Body snapshot, Note preview, **pull-to-refresh** (Watch BLE → Server sync), and quick-action buttons.
2. **Workout (`WorkoutHomeScreen` + Execution Flows, Epics 12–14):**
   - Pinned `WatchDateHeader` (`allowFutureDates = true`), Mon–Sun weekly split strip (`Edit Split` mode + date overrides), Plan Goal/Why card, dismissible Readiness Nudge, Resume Active Session banner, Quick Start (`Cardio` / `Strength`), Exercise Manager (`beginner_exercises.json` seed + custom CRUD), and `WorkoutPlanBuilderScreen`.
   - `ActiveWorkoutChecklistScreen` (non-linear execution, Room persistence), `StrengthExecutionScreen` (per-set weight/reps/timed holds, `Last time`, double-progression hint, rest timer, YouTube form demo), and `CardioExecutionScreen` (`WorkoutBleForegroundService` streaming `0x77`/`0x78` live HR, Tanaka zones, zone drift alerts, calorie source override).
3. **Diet (`DietScreen` + `FoodPickerScreen` + `DietScannerScreen`, Epics 8–10, 17–18):**
   - Pinned `WatchDateHeader` (`allowFutureDates = true`), Compose `Canvas` calorie ring with 5 goal-mode polarity colors, `0%`/`50%` eat-back toggle, P/C/F + optional Fiber/Sugar/Sodium/BF%, `#alcohol` `daily_notes` auto-tagging, `+250ml` hydration bar, `Copy Yesterday`, `Save as Combo`, and `NutritionGoalsSheet`.
   - Streamlined Quick Actions (`Snap / Scan` and `1-Tap`), `FoodPickerScreen` (`Smart` `★ Favorites` + multipliers, `Combos`, `Manual`), unified Google-Translate-style `DietScannerScreen` (live CameraX barcode + `Snap Photo` + `Gallery` picker with priority-ordered `1 > 2 > 3` barcode lookup: Local Room → LAN/VPN-gated Home Server → Direct Mobile Open Food Facts with `PENDING_PUSH` caching and per-profile opt-out → EN/JP OCR [*Save to Pending Instead*] → multi-angle `mealGroupUuid` Pending Meal + GPS), `ACTION_SEND`/`ACTION_SEND_MULTIPLE` Share Sheet (`ShareImportSheet` with editable EXIF eaten time & auto-inferred meal slot), and in-slot Pending Meals + Logged Meal Photo Gallery (`PendingMealDetailSheet`, `LoggedMealDetailSheet` with Google Maps & per-photo discard).
4. **Body (`BodyScreen`):** Unit-aware (`kg`/`lb`, `cm`/`ft'in"`) Body Weight & Height tracker with BMI readout, 30-day sparkline, and offline add/edit/delete history.
5. **Notes (`NotesScreen`):** Pinned `WatchDateHeader` (`allowFutureDates = true`), Daily Notes & Sleep Ground-Truth editor (bedtime/wake time, sleep quality 1–5, naps, tags, notes) — 100% offline with draft protection.
6. **Metric Detail (`MetricDetailScreen`):** Interactive `Canvas` charts + touch scrub readout for Energy, Sleep, Heart Rate, Steps, Stress/HRV, SpO2, Body Weight, and **Watch Battery** (`MetricType.BATTERY`, `1D`/`7D`/`30D` with charging markers), with pinned `WatchDateHeader` date switching and **"Measure Live"** (`0x69`/`0x6A`) directly inside Heart Rate, SpO2, and Stress/HRV views.
7. **Settings & Watch (`SettingsScreen`, pushed from Top-Right Profile Avatar):**
   - **Profile:** Multi-profile switcher with per-profile watch/data isolation, **Add Profile**, offline-to-server linking (`AD-016`), and `ProfileEditorSheet` (Avatar, Display Name, Units, Timezone, Birth Year + `~Age` preview, Sex).
   - **Watch (`WatchSectionCallbacks.kt`):** Always-available unified paired-watch card (tappable battery pill → `MetricType.BATTERY`, last sync age, `Find Watch`), Watch Sensor Settings (`0x16`/`0x2C`/`0x36`/`0x38`), and configurable Low-Battery Alerts (`5%–50%` threshold, 1x per discharge cycle, auto-dismiss on charge).
   - **Server & App:** Local & optional Remote/VPN URLs, API token, sync diagnostics, Local Wi-Fi SSIDs (auto-detected), offline retention window (`1M`–`3Y`), per-profile **Diet & Scanner** (`Open Food Facts Lookup` toggle, default enabled), Theme (`System`, `Light`, `Dark`), and open-source licenses.

---

## 4. Extensibility for Future Roadmap Phases

The Room database (`v4`), sync envelope, and Compose navigation are structured so upcoming features plug in cleanly across both `android_app/` and `web_dashboard/`:
- **Implemented (`Epics 8–18`):** Diet & Calorie Tracking (with unified `Snap / Scan`, Share Sheet, multi-angle Meal Photo Inbox, and LAN/VPN-gated direct Open Food Facts lookup) and Gym & Workout Tracking (`0x77`/`0x78` live HR, strength/cardio UIs, weekly split, AI planner).
- **Upcoming Phases:** Body Circumferences & Blood Pressure, Blood Glucose/CGM, and Local/Watch Measurement & Medication Reminders.

---

## 5. Non-Goals (MVP v1)

- No iOS client in MVP v1 (Android-first; however, the `/api/v1/sync/mobile/{push,pull}` API and `devices.os_ble_address` are platform-agnostic so a future `ios_app/` using Swift/SwiftUI + CoreBluetooth can plug in with zero backend rework).
- No third-party cloud backend or Google Fit / Health Connect sync (can be considered separately later).
- No fabricated One-Key Measurement SpO2/Fatigue or watch-estimated BP values.
- No on-device Energy Score re-implementation in v1 (server remains authoritative for `energy_scores_5m`, synced down to Android).
