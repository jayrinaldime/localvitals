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
  - Pull-to-refresh on `Today` and `Logs` always runs **Watch BLE sync first** when a watch is paired, followed by **Server sync** when reachable, regardless of Home vs. Away state (`AD-014`). No background BLE or server sync daemons run (`AD-005`).

### 3.4 Mobile UI Screens (MVP v1 + Epic 7)
1. **Today Dashboard:** Pinned shared date header (`WatchDateHeader`), daily KPIs (Energy Score, Sleep, uniform 2×2 vitals grid for Resting HR, Steps, SpO2, HRV/Stress), Body snapshot, Note preview, **pull-to-refresh** (Watch BLE → Server sync), and quick-action buttons.
2. **Logs (Notes & Body):**
   - Daily Notes & Sleep Ground-Truth editor (pinned `WatchDateHeader`, bedtime/wake time, sleep quality 1–5, tags, notes) — works 100% offline.
   - Body Weight & Height tracker (unit-aware `kg`/`lb`, `cm`/`ft'in"`, BMI readout, recent history list with add/edit/delete) — works 100% offline.
3. **Metric Detail (`MetricDetailScreen`):** Interactive `Canvas` charts + touch scrub readout for Energy, Sleep, Heart Rate, Steps, Stress/HRV, SpO2, Body Weight, and **Watch Battery** (`MetricType.BATTERY`, `1D`/`7D`/`30D` with charging markers), with pinned `WatchDateHeader` date switching and **"Measure Live"** (`0x69`/`0x6A`) directly inside Heart Rate, SpO2, and Stress/HRV views.
4. **Watch:** Always-available unified paired-watch card (tappable battery pill → `MetricType.BATTERY`, last sync age, `Find Watch`), Watch Sensor Settings (`0x16`/`0x2C`/`0x36`/`0x38`), and configurable Low-Battery Alerts (`5%–50%` threshold, 1x per discharge cycle, auto-dismiss on charge).
5. **Settings (`Server` & `Local Wi-Fi`):** Local & optional Remote/VPN URLs, API token, sync diagnostics (Connection mode: `Local LAN` / `Remote / VPN` / `Offline` / `Local Only`, Last Watch Sync, Last Server Sync, Pending count), active profile management (`ProfileEditorSheet` with Avatar, Display Name, Units, Timezone, Birth Year + `~Age` preview, Sex selector, multi-profile switcher with per-profile watch/data isolation, **Add Profile**, and offline-to-server linking per `AD-016`), Local Wi-Fi SSIDs (with automatic current-SSID detection and input pre-fill in `ManageHomeWifiSheet`), offline retention window (`1M`/`3M`/`6M`/`1Y`/`2Y`/`3Y`), Theme (`System`, `Light`, `Dark`), and local DB diagnostics.

---

## 4. Extensibility for Future Roadmap Phases (Post-MVP)

The Room database, sync envelope, and Compose navigation are intentionally structured so upcoming features plug in cleanly across both `android_app/` and `web_dashboard/`:
- **Phase 2 — Gym & Workout Tracking:** Offline gym logger, live `0x69(type=1)` HR overlay, per-machine PRs, and bidirectional sync of `workout_plans` / `workout_sessions` / `workout_sets`.
- **Phase 3 — Body Circumferences & Blood Pressure:** Offline manual entry + future direct BLE cuff/scale/tape ingestion.
- **Phase 4 — Diet & Calorie Tracking, Blood Glucose/CGM, and Local/Watch Reminders.**

---

## 5. Non-Goals (MVP v1)

- No iOS client in MVP v1 (Android-first; however, the `/api/v1/sync/mobile/{push,pull}` API and `devices.os_ble_address` are platform-agnostic so a future `ios_app/` using Swift/SwiftUI + CoreBluetooth can plug in with zero backend rework).
- No third-party cloud backend or Google Fit / Health Connect sync (can be considered separately later).
- No fabricated One-Key Measurement SpO2/Fatigue or watch-estimated BP values.
- No on-device Energy Score re-implementation in v1 (server remains authoritative for `energy_scores_5m`, synced down to Android).
