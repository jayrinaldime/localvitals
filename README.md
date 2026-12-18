# LocalVitals — Local-First Multi-Device Personal Health Platform

[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](./LICENSE)

**LocalVitals** is a **100% offline, zero-telemetry, self-hosted personal health platform** designed to free everyday Bluetooth health devices from proprietary cloud silos and give you permanent ownership of your own health data.

## What Is LocalVitals All About?

Most consumer Bluetooth health devices — smartwatches, smart scales, body tape measures, blood pressure cuffs, pulse oximeters, and blood glucose meters — lock your personal biometrics behind vendor apps, cloud accounts, third-party trackers, and sometimes even fabricated metrics.

**LocalVitals** replaces vendor cloud apps with a **single, local-first personal health hub** that speaks directly to your devices over local Bluetooth Low Energy (BLE):

- **Your data belongs to you** — zero cloud accounts, zero trackers, zero vendor lock-in; everything is stored in your own local SQLite (or PostgreSQL/MySQL) database.
- **Only real, hardware-verified metrics** — built directly against verified local BLE protocols, omitting cloud telemetry and fabricated readings.
- **Multi-device, local-first today** — end-to-end support for the **VWAR Air Ultra Smart Band** (`HK13` / QCWireless BLE), **Omron `KRD-703T` / `HBF-702T` Smart Scale** (WLP BLE), and **Renpho `R-Y002` Smart Body Tape Measure** (zero-pairing BLE), with blood pressure cuffs, pulse oximeters, glucose meters, and thermometers on the roadmap.
- **Multi-user & multi-watch ready** — health history belongs permanently to user profiles (not hardware MACs), with overlap-aware multi-device merging.
- **Works at home and on the go** — automatic home syncing via Linux BlueZ + Home Assistant MQTT, plus an offline-first Android app with bidirectional server sync and away-from-home BLE handoff.

---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App`

## Current State & What It Can Do

LocalVitals is actively used and implemented as a monorepo with six integrated components:

### 1. Shared Core Library (`core/`)
- **Verified BLE Protocols:**
  - **Smartwatch (`HK13` / QCWireless):** 16-byte command channel + `0xBC` BigData CRC-16/MODBUS framing for Heart Rate (`0x15`), Sleep & Naps (`0x27`/`0x44`), Steps/Calories/Distance (`0x43`), Hourly & Manual SpO2 (`0x2A`/`0x49`), Stress (`0x37`), HRV (`0x39`), Battery/Charging (`0x03`), Live On-Demand Measurements (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Find Device (`0x50`), Sensor Configs (`0x16`/`0x2C`/`0x36`/`0x38`), and `0xFF` Factory Reset + history probe.
  - **Smart Scale (`Omron KRD-703T` / `HBF-702T`):** Read-only WLP sync (`BleScaleDriver` registry) decoding 14 hardware + 9 derived body composition metrics + 4-bit rating codes and BLE Battery (`0x2A19`).
- **Multi-User Database (`v2+` ORM):** SQLAlchemy 2.x schema (SQLite WAL default, PostgreSQL/MySQL compatible) with schema-enforced deduplication, ORM-driven `v1 → v2` migration (`watchctl db migrate`), overlap-aware multi-watch merging, dated weight/height/scale logs, and 11-part body tape measurements (`body_measurements`).
- **Transparent Analytics:** Host-computed 288×5-min **Energy Score (Body Battery)**, period trends & correlations, body composition & tape symmetry/WHtR/WHR/Navy BF% analytics, Weekly Adaptive TDEE, gym PRs/volume/calorie reconciliation, and a compact LLM health report builder.

### 2. Web Dashboard (`web_dashboard/`)
Offline FastAPI + React/TypeScript/ECharts SPA served locally (default `http://127.0.0.1:8765`):
- **Overview & 24h Timeline:** Synchronized 6-chart intraday timeline (with meal markers and workout HR overlays) plus `7D` / `30D` / `90D` / `1Y` trend and correlation views.
- **Body (`/body`):** Independent per-profile units (`metric` / `imperial`), Omron smart scale composition (14+9 metrics + rating badges), manual weight & height logging with BMI/trend charts, and a **Tape Measurements** tab with synchronized circumference & symmetry charts.
- **Diet (`/diet`):** Daily calorie & macro budgets, goal modes (`fat_loss`, `lean_bulk`, `recomp`, `maintenance`, `performance`), Weekly Adaptive TDEE, pending meal photo viewer, and a personal Food Library.
- **Workouts (`/workouts`):** 8-week muscle volume analytics, personal records (PRs), split & workout plan builder, and 24h workout HR overlays.
- **Daily Notes (`/notes`):** Daily context journaling and ground-truth sleep window overrides (automatically reflected across KPIs and charts without mutating raw watch telemetry).
- **Profiles & Devices (`/device`):** Multi-user profile switching (birth date/age, sex, independent units, local `256×256` WebP avatars), 2-step onboarding wizard, multi-watch assignment, Smart Scales pairing/slot mapping/rate-limit settings, and Watch Sensor Settings UI.
- **Live Freshness & API Auth:** Active-tab change-aware auto-refresh (`GET /api/v1/version`), optional `WATCH_API_TOKEN` Bearer authentication, and interactive Swagger docs at `/api/docs`.

### 3. Android Companion App (`android_app/`)
Offline-first **Native Kotlin + Jetpack Compose + Room (`v7`)** app (`minSdk 35` / Android 15+):
- **5-Tab Layout:** `Today · Workout · Diet · Body · Notes` plus a top-right Profile/Watch/Settings header.
- **Bidirectional Server Sync & BLE Handoff:** Syncs with your home server over Local LAN or optional remote/VPN URL with configurable `1M–3Y` offline retention, automatically handing off watch BLE sync when away from home.
- **Body & Tape Capture:** Redesigned Omron smart scale weigh-in sheets (independent units & rating badges) synced from the server, plus direct zero-pairing **Renpho `R-Y002`** BLE body tape capture (`TapeCaptureScreen` + interactive ruler dial) and manual entry.
- **Direct Watch Control:** BLE sync, 8 interactive metric detail charts (including Battery history and in-detail **Measure Live** for HR/SpO2/HRV/Stress), sensor settings, Find Device, and configurable low-battery notifications (`5%–50%`).
- **Diet & Smart Capture:** 1-tap Smart Picker plus unified `Snap / Scan` cascade (direct Open Food Facts / server Barcode lookup → EN/JP Nutrition Facts OCR → multi-angle Meal Photo Inbox with GPS & Share Sheet import).
- **Gym & Cardio Tracking:** Split schedule, non-linear exercise checklist, per-set strength progression, and live HR cardio foreground tracking (`0x77`/`0x78`).
- **OTA Distribution:** Automated APK builds published to **GitHub Releases** for zero-account automatic updates via **Obtainium**.

### 4. Home Sync Server (`sync_server/`)
Always-on Dockerized Linux BlueZ daemon (`uv run sync-server` or `docker compose up -d`):
- Dynamic multi-user active-assignment discovery and passive BLE presence scanning (zero extra device battery drain).
- Automatic 30-minute incremental `SyncEngine` syncs, sensor config drift repair, and sequential shared-adapter **Omron `KRD-703T`** smart scale sync (`ScaleSyncScheduler`).
- Per-profile **Home Assistant MQTT** auto-discovery (presence, battery, worn state, HR, SpO2, stress, sleep/activity, scale weigh-ins) and bidirectional HA → Watch `find_device` / `vibrate` commands.
- Prebuilt container images published to **GitHub Container Registry (`ghcr.io`)**.

### 5. CLI (`cli/` — `watchctl`) & Diagnostic Scripts (`scripts/`)
- Terminal interface for manual BLE sync, live sensor streaming, sensor config, profile/device management, body & diet logging, DB migrations, integrity verification, and CSV/JSON exports.
- Thin standalone BLE diagnostic scripts in [`scripts/`](./scripts/README.md).

### 6. AI Health Skill (`skills/watch-health/`)
- Backend-only Antigravity skill talking exclusively to the `web_dashboard` REST API (`WATCH_API_URL`, optional `WATCH_API_TOKEN`, optional `WATCH_PROFILE_SLUG` / `--user`) using Python stdlib only.
- Provides grounded health insights (biometrics, sleep, body weight/BMI, diet, workout volume/PRs), remote watch/body/diet/notes logging, and AI-assisted workout plan authoring.

---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App`

## Tech Stack

| Layer | Technologies |
| ---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App` | ---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App` |
| **Core & CLI (Python)** | Python 3.11+, `uv`, `bleak`, `SQLAlchemy 2.x`, `Pydantic v2`, `Pandas`, `paho-mqtt` |
| **Web Dashboard** | FastAPI + Uvicorn (backend), React + TypeScript + Vite + Tailwind CSS + Apache ECharts + TanStack Query (frontend) |
| **Android App** | Native Kotlin, Jetpack Compose, Room (SQLite), Native `BluetoothGatt`, Retrofit/OkHttp, CameraX, Vico |
| **Deployment & CI/CD** | Docker Compose, GHCR (`ghcr.io`), GitHub Actions, GitHub Releases + Obtainium |
| **Quality** | `pytest`, `ruff`, `black`, `mypy`, Biome, `tsc`, JUnit 5, `ktlint` |

---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App`

## Quick Start

### 1. Local CLI & Web Dashboard

```bash
# Install workspace dependencies
uv sync

# Sync health data from your watch into local SQLite (zero duplicates)
uv run watchctl sync

# Verify database integrity, foreign keys, and zero duplicates
uv run watchctl verify

# View today's offline summary
uv run watchctl summary

# Start the local web dashboard (API + built React/ECharts SPA)
uv run web-dashboard
# -> UI:   http://127.0.0.1:8765
# -> Docs: http://127.0.0.1:8765/api/docs
```

> **Note:** `uv run watch-viz` is also supported as an alias for `uv run web-dashboard`. If editing `web_dashboard/frontend/`, rebuild the SPA with `cd web_dashboard/frontend && bun install && bun run build`.

### 2. Self-Hosted Home Server (Docker Compose + GHCR)

Run both `sync-server` and `web-dashboard` on a Linux host with BlueZ:

```bash
cp .env.template .env
# Edit .env with your watch MAC, MQTT broker, timezone, and optional WATCH_API_TOKEN
docker compose up -d
```

See [`sync_server/README.md`](./sync_server/README.md) for BlueZ D-Bus, BLE adapter pinning (`BLE_ADAPTER`), and Home Assistant MQTT setup.

### 3. Android Companion App

Download the latest signed APK from **GitHub Releases** (or track this repository in **Obtainium** for automatic updates), then point the app to your `web_dashboard` LAN / VPN URL in Settings. See [`android_app/docs/prd.md`](./android_app/docs/prd.md) for full details.

---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App`

## `watchctl` CLI Reference

| Command | Description |
| ---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App` | ---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App` |
| `watchctl db migrate [--dry-run]` | Upgrade a legacy `v1` database to `v2` multi-user schema (ORM copy/swap + SHA-256 backup) |
| `watchctl profile <create\|list\|edit\|use\|delete>` | Manage user profiles (display name, slug, timezone, merge strategy, default profile) |
| `watchctl device <list\|add\|remove>` | Assign/unassign watches per profile (`>1d` history probe on add, BLE `0xFF` reset on remove) |
| `watchctl [--user SLUG] sync [--days N] [--only ...] [--save-raw]` | Pull health history into DB with zero duplicates (auto incremental sync bridging unworn gaps) |
| `watchctl info` | Read Firmware/Hardware revisions, sync clock, decode `0x01`/`0x3C` capability bitmasks |
| `watchctl battery` | Read battery % & charging state (`0x03`) and evaluate Low Battery alert (`<= 10%`) |
| `watchctl sync-time` | Sync host local clock & timezone to watch (`0x01`) |
| `watchctl find` | Trigger **Find Device** vibration alert (`0x50 [0x55, 0xAA]`) |
| `watchctl worn [--duration 10]` | Check whether the watch is currently worn (charging check + PPG `0x69` wear probe) |
| `watchctl config get` / `watchctl config set ...` | Read/write continuous HR (`0x16`), timed SpO2 (`0x2C`), Stress (`0x36`), and HRV (`0x38`) |
| `watchctl live <hr\|spo2\|stress\|hrv> [--duration 30]` | Stream real-time sensor readings (`0x69`/`0x6A`) and persist final reading to DB |
| `watchctl energy [--date YYYY-MM-DD]` | Compute/recompute 288×5-min Energy Score (`BodyBattery`) from DB via Pandas |
| `watchctl summary [--date YYYY-MM-DD]` | Print offline daily health summary JSON from DB |
| `watchctl history <hr\|steps\|sleep\|spo2\|stress\|hrv\|energy\|battery>` | Query stored metric history offline |
| `watchctl [--user SLUG] body <weight\|height\|tape> <add\|list\|delete>` | Log, list, or delete dated body weight, height, and circumference tape measurements |
| `watchctl scale <scan\|pair\|list\|sync\|inspect\|map-slot\|settings>` | Scan, pair, inspect, map user slots, and sync Omron `KRD-703T` smart scales |
| `watchctl [--user SLUG] diet <summary\|log\|goals\|foods>` | Inspect diet summaries, log meals, update nutrition goals, or search the food library |
| `watchctl verify` | Run integrity check, foreign-key check, duplicate audit, and sync run coverage report |
| `watchctl export <table\|all> --format csv\|json --out <path>` | Export tables via Pandas |

> **Connection behavior:** `watchctl` automatically tries the cached OS BLE address/UUID first (10s timeout) and falls back to a 60s BLE scan if unreachable. Use `--address <ADDR>` to force a specific address or `--no-cache` to force a fresh scan.

---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App`

## Roadmap (What's Next)

Planned enhancements are tracked in [`roadmap/README.md`](./roadmap/README.md), including:
- **Device Digital Twin & Hexagonal Multi-Device BLE Architecture** — pluggable local BLE drivers and virtual digital twins to onboard additional hardware with zero regressions ([`roadmap/device_digital_twin_architecture.md`](./roadmap/device_digital_twin_architecture.md)).
- **Additional Direct-BLE Home Health Devices** — Blood Pressure Monitor, Pulse Oximeter, Blood Glucose Monitor (BGM/CGM), and Real-Time Body Temperature Monitor (plus gated Phase 6 `0x181C` scale profile write-back).
- **Satellite Bluetooth Scanners** — distributed Raspberry Pi / Linux BLE proxies for whole-home coverage.
- **3D Body Measurement Visualization & Fit Advisor** — metrically accurate 3D body view (prototype on branch `prototype/body-3d-visualization`).
- **Recurring Measurement & Medication/Supplement Reminders** and deeper Home Assistant MQTT entities/blueprints.

---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App`

## Documentation & Tests

- **Roadmap & Future Scope:** [`roadmap/README.md`](./roadmap/README.md)
- **Unified Architectural Design:** [`architectural_design.md`](./architectural_design.md)
- **PRDs:** [`prd.md`](./prd.md) · [`web_dashboard/prd.md`](./web_dashboard/prd.md) · [`sync_server/prd.md`](./sync_server/prd.md) · [`android_app/docs/prd.md`](./android_app/docs/prd.md)
- **Decisions Log:** [`decisions.md`](./decisions.md)
- **Standalone Feature Scripts:** [`scripts/README.md`](./scripts/README.md)
- **BLE Protocol & Security Analysis:** [`docs/bluetooth_spec.md`](./docs/bluetooth_spec.md) · [`docs/watch_capability_investigation.md`](./docs/watch_capability_investigation.md) · [`docs/security_analysis.md`](./docs/security_analysis.md)

```bash
# Run Python test suite and linters
uv run pytest -v
uv run ruff check core cli web_dashboard/backend sync_server scripts/_ble_common.py skills/watch-health/scripts
uv run black --check core cli web_dashboard/backend sync_server scripts/_ble_common.py skills/watch-health/scripts
```

---

## Supported Devices & How They Connect

LocalVitals connects each device over local BLE using the path that fits how you actually use it—either through the **Home Sync Server** (which feeds the Web Dashboard and syncs to your phone) or directly from the **Android Mobile App** (which pushes to the Home Server and Web Dashboard):

| Device | Metrics & Capabilities | Connection to Web Dashboard (`web_dashboard/`) | Connection to Mobile App (`android_app/`) |
| --- | --- | --- | --- |
| **VWAR Air Ultra Smart Band** (`HK13_XXXX`, QCWireless / Oudmon BLE) | Continuous HR (`5m`), Sleep & Naps, 15m Steps/Calories/Distance, SpO2, Stress, HRV, Battery, Live On-Demand (`0x69`/`0x6A`), Live Workout HR (`0x77`/`0x78`), Sensor Configs, Find Device (`0x50`) | **Via Home Sync Server (`sync_server`):** Linux BlueZ daemon runs passive presence scans and 30-min incremental syncs into the shared DB; Web reads it live (plus Home Assistant MQTT) | **Direct Phone BLE + Server Sync:** Syncs directly over Android `BluetoothGatt` when away from home, and syncs bi-directionally with the Home Server on LAN/VPN (`BleHandoffController`) |
| **Omron Smart Scale** (`KRD-703T` / `HBF-702T`, Omron WLP BLE) | **14 hardware + 9 derived** body composition metrics (weight, BMI, body fat %, skeletal muscle %, visceral fat, whole-body & segmental subcutaneous fat/muscle, BMR, metabolic age, FFMI, FMI, 4-bit rating badges) + Battery (`0x2A19`), mapped across up to 4 user slots | **Via Home Sync Server (`sync_server`):** Paired once via `watchctl scale pair` or Web `/device` → **Smart Scales** (16-byte WLP key); `ScaleSyncScheduler` polls sequentially on the shared Linux BlueZ adapter and writes to `/body` | **Via Server Sync (No direct phone BLE):** Weigh-ins synced by the Home Server flow automatically to the Android `Body` tab over LAN/VPN bidirectional sync |
| **Renpho Smart Body Tape Measure** (`R-Y002` V2 / FW `5.0`, Zero-Pairing BLE) | Real-time circumference measurements (`cm` / `in`) across 11 body parts (neck, shoulders, chest, waist, hips, left/right bicep, forearm, thigh, calf) + derived `WHtR`, `WHR`, Navy body fat %, and limb symmetry | **Via Mobile Sync or Manual Web Entry:** Measurements captured on the phone sync to the Home Server via `/api/v1/sync/mobile/push` and appear on `/body` → **Tape Measurements** (also supports manual web entry) | **Direct Phone BLE (`TapeCaptureScreen`):** Zero-pairing BLE connection directly from the phone—streams live tape pulls and `0x93` LED mode jumps into an interactive ruler dial |

> **Connection Flow Summary:**  
> `Smartwatch` ⇄ *(Linux BlueZ `sync_server` or Android BLE)* ⇄ `Shared DB / Web Dashboard` ⇄ *(LAN/VPN Bidirectional Sync)* ⇄ `Android App` ⇄ *(Direct Zero-Pairing BLE)* ⇄ `Body Tape Measure`  
> `Smart Scale` → *(Linux BlueZ `sync_server` WLP)* → `Shared DB / Web Dashboard` → *(LAN/VPN Bidirectional Sync)* → `Android App`

## License

This project is licensed under the **Apache License 2.0** — see the [`LICENSE`](./LICENSE) file for details.
