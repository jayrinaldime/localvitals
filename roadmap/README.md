# Project Roadmap & Future Scope

This directory tracks planned features and future scope for the **VWAR Air Ultra Smart Band (`HK13_XXXX`) Local-First Companion Platform**. Each planned feature lives in its own Markdown file so it can be refined independently before turning into a full subproject PRD/implementation.

---

## Long-Term Vision: Unified Personal Health Hub

The goal of this project is to serve as **one single, local-first personal health platform** where **all** health tracking data lives under your own control—with zero cloud lock-in and zero third-party telemetry:
- **Wearable Biometrics:** Continuous HR, Sleep/Naps, Steps/Activity, SpO2, Stress, HRV, and Energy Score from `HK13_XXXX` (synced seamlessly at home via `sync_server` and on the go via `android_app`).
- **Fitness & Strength Training:** Live-HR workouts, per-machine sets/reps/weights, personal records, and structured/AI-assisted workout plans.
- **Clinical, Nutrition & Body Metrics:** Weight, body measurements, real external blood pressure readings, finger-prick & CGM blood glucose, daily calorie/diet tracking, medication/supplement schedules & adherence, and daily context/sleep notes (`daily_notes`)—extensible to additional personal health domains over time (e.g., lab results).
- **Unified Access & Automation:** One shared SQLAlchemy database (`core/`) powering `web_dashboard`, `android_app`, Home Assistant automations, and AI health insights (`watch-health` skill).

---

## Current State (Implemented)

Today, the platform runs as a local-first Python & Web monorepo:
- **Shared Core (`core/`):** Verified BLE GATT protocol codecs (including `0xFF` factory reset & history probe), SQLAlchemy 2.x `v2` multi-user ORM with ORM-driven `v1 → v2` migration (`watchctl db migrate`), overlap-aware multi-watch merging, `SyncEngine` (routing to active user assignments + desired-vs-actual config reconciliation), dated per-profile body weight & height logs (`body_weight_logs`, `body_height_logs`, BMI & rolling trends, `D-019`), Energy Score / trend analytics, and shared LLM health report builder (`D-018`, `D-019`).
- **Home Sync Server (`sync_server/`):** Always-on Python Docker daemon on a self-hosted Linux server dynamically discovering active user-watch assignments for passive BLE presence scans, automatic incremental syncs, config drift repair, and per-profile Home Assistant MQTT integration (`D-018`).
- **Web Dashboard (`web_dashboard/`):** FastAPI + React/ECharts SPA with multi-user profile switching (including birth year/age, sex, and local WebP avatars), 2-step onboarding wizard, multi-watch `/device` management + Watch Sensor Settings UI (`D-013`), unit-aware `/body` weight & height tracking with BMI & trend charts (`D-019`), daily journaling & sleep ground-truth overrides (`daily_notes`), Bearer-authenticated `/api/v1/*` endpoints (`D-014`), and active-tab change-aware auto-refresh (`D-016`, `D-018`).
- **Android Companion App (`android_app/`):** Offline-first Native Kotlin + Jetpack Compose + Room companion app with bidirectional server sync (`D-020`), direct `HK13_XXXX` BLE sync + sensor settings, always-available watch controls (`AD-014`), Home Wi-Fi server sync routing (`BleHandoffController`), pinned `WatchDateHeader` + uniform 2×2 vitals grid, Today dashboard + 8 interactive metric detail charts (including `MetricType.BATTERY` and in-detail **"Measure Live"**), configurable low-battery notifications, and Obtainium GitHub Releases CI/CD.
- **AI Health Skill (`skills/watch-health/`):** Grounded health insights (factoring in profile age/sex and body weight/height/BMI trends) and remote watch/body-log actions via the `web_dashboard` HTTP API (`WATCH_API_URL` / `WATCH_API_TOKEN` / `WATCH_PROFILE_SLUG` + `--user`, `D-014`, `D-015`, `D-018`, `D-019`).
- **CLI (`cli/`):** `watchctl` for database migration (`db migrate`), profile/device management (`profile`, `device`), body weight/height logs (`body weight|height`), manual BLE sync, live measurements, sensor config, and user-scoped offline queries (`--user`).

---

## Planned Features

| Feature | Status | Summary | Spec |
| --- | --- | --- | --- |
| **Satellite Bluetooth Scanners (Remote BLE Proxies)** | Planned | Distributed Raspberry Pi / Linux BLE satellites (extensible to ESPHome) that extend home coverage and automatically route presence, syncs, and commands via the nearest scanner | [`satellite_ble_scanners.md`](./satellite_ble_scanners.md) |
| **Deeper Home Assistant Integration** | Exploratory | Expand MQTT entities (Energy Score, HRV, anomalies), HA→watch commands (`sync_now`, live measurements, haptic patterns), automation blueprints, and room-level BLE presence | [`home_assistant_integration.md`](./home_assistant_integration.md) |
| **Gym & Workout Tracking + AI Planning** | Planned | Workout-type-specific mobile UIs (cardio live HR/timer/calories + strength muscle-group & variable per-set weight/reps), weekly split schedules (Push/Pull/Cardio), phone-to-server sync, PR tracking, web plan builder, and AI-generated workout plans | [`gym_workout_tracking.md`](./gym_workout_tracking.md) |
| **Body Measurements, Weight & Blood Pressure** | In Progress (Weight & Height Done — `D-019`) | Manual dated weight & height tracking, BMI, trends, and `watch-health` integration implemented (`D-019`); circumference body measurements & external blood pressure logging still planned | [`body_metrics_and_blood_pressure.md`](./body_metrics_and_blood_pressure.md) |
| **3D Interactive Body Measurement Visualization** | Prototype (`prototype/body-3d-visualization`) | Metrically accurate 3D human body figure in `web_dashboard` with realistic anatomical growth, poses/motion, before/after comparison, and local progress photo uploads (standalone frontend prototype available on branch `prototype/body-3d-visualization`) | [`body_measurement_3d_visualization.md`](./body_measurement_3d_visualization.md) |
| **Clothing Size Fit Advisor & 3D Garment Try-On** | Planned | Parse retail product size charts & images (Chrome MCP / paste / screenshot + Vision LLM), compute `S`–`3XL` fit against `body_measurements`, and render Blender-authored parametric `.glb` garments + fit heatmap on the 3D body | [`clothing_size_and_3d_tryon.md`](./clothing_size_and_3d_tryon.md) |
| **Blood Glucose (Finger-Prick & CGM)** | Planned | Log pin-prick BGM readings and ingest Continuous Glucose Monitor (CGM) streams with TIR analytics and 24h timeline correlation | [`blood_glucose_and_cgm.md`](./blood_glucose_and_cgm.md) |
| **Bluetooth SpO2 (Pulse Oximeter) Sensor** | Planned | Direct BLE sync (`0x1822` / vendor GATT) for an owned home pulse oximeter with spot-check & continuous oxygenation capture, source provenance, and 24h timeline overlay | [`ble_spo2_sensor.md`](./ble_spo2_sensor.md) |
| **Bluetooth Blood Pressure Monitor** | Planned | Direct BLE sync (`0x1810` / vendor GATT) for an owned home blood pressure cuff capturing SBP/DBP/MAP/Pulse and cuff flags into `blood_pressure_readings` | [`ble_blood_pressure_monitor.md`](./ble_blood_pressure_monitor.md) |
| **Bluetooth Smart Scale (Body Weight)** | Planned | Passive BLE advertisement / GATT (`0x181D`/`0x181B`) capture for an owned home smart scale logging stabilized weight & body composition with multi-user attribution | [`ble_body_weight_scale.md`](./ble_body_weight_scale.md) |
| **Bluetooth Smart Body Tape Measure** | Planned | Direct BLE streaming & guided body-part session capture for an owned smart tape measure logging circumferences (waist, chest, limbs) into `body_measurements` and the 3D body view | [`ble_body_tape_measure.md`](./ble_body_tape_measure.md) |
| **Bluetooth Blood Glucose Monitor (BGM)** | Planned | Hardware selection and direct BLE sync (`0x1808` + RACP `0x2A52`) for a Bluetooth finger-prick glucose meter feeding incremental readings into `glucose_readings` | [`ble_blood_glucose_monitor.md`](./ble_blood_glucose_monitor.md) |
| **Bluetooth Real-Time Body Temperature Monitor** | Planned | Direct BLE streaming (`0x1809` / vendor GATT or passive broadcast) for an owned real-time fever thermometer updating every few seconds, with fever alerts, Home Assistant MQTT, and 24h timeline overlay | [`ble_body_temperature_monitor.md`](./ble_body_temperature_monitor.md) |
| **Diet & Calorie Counting Tracking** | Planned | Fast 1-tap repeat item picker (with recency/weekly suggestions), manual entry, and camera scanning (barcode/Open Food Facts, photo recognition, Nutrition Facts OCR), plus calorie balance & post-meal glucose correlations | [`diet_and_calorie_tracking.md`](./diet_and_calorie_tracking.md) |
| **Recurring Measurement Reminders** | Planned | Configurable daily/weekly/custom reminders for blood pressure, weight, body measurements, glucose, and notes with completion awareness | [`measurement_reminders.md`](./measurement_reminders.md) |
| **Medication & Supplement Reminders & Scheduling** | Planned | Schedule fixed, interval/rolling, cyclic, or PRN medication doses, track next-dose countdowns & intake adherence, and deliver local/HA/watch reminders | [`medication_reminders.md`](./medication_reminders.md) |

---

## Completed (`done/`)

| Feature | Decision | Summary | Spec |
| --- | --- | --- | --- |
| **Web Dashboard: Watch Config Settings UI** | `D-013` | View/edit desired watch sensor settings (`0x16`/`0x2C`/`0x36`/`0x38`) in `web_dashboard` with `sync_server` desired-vs-actual DB handoff | [`done/web_dashboard_watch_config.md`](./done/web_dashboard_watch_config.md) |
| **Remote API Support for `watch-health` Skill** | `D-014` | Query health data and trigger actions via the backend HTTP API instead of direct DB access, keeping the skill DB-agnostic and remote-capable | [`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md) |
| **Web Dashboard Auto-Refresh (Active-Tab Freshness)** | `D-016` | Change-aware active-tab & focus catch-up polling (`GET /api/v1/version`, default 20m, configurable `Off`/`15m`/`20m`/`30m`), midnight rollover, and form draft protection | [`done/web_dashboard_auto_refresh.md`](./done/web_dashboard_auto_refresh.md) |
| **Multi-User Profiles & User-Owned Health Data** | `D-018` | `v2` user-owned ORM schema + ORM copy/swap migration (`watchctl db migrate`), overlap-aware multi-watch merging, BLE `0xFF` reset & `>1d` history probe, profile/watch management UI & CLI, dynamic multi-user `sync_server` + per-profile HA MQTT, and `watch-health` `WATCH_PROFILE_SLUG` / `--user` | [`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md) |
| **Android Mobile Companion App** | `D-020` | Offline-first Kotlin/Compose/Room app with bidirectional server sync, away-from-home `HK13_XXXX` BLE sync & watch control, Home Wi-Fi handoff, Today dashboard + 7 interactive metric detail charts, and Obtainium GitHub Releases CI/CD | [`done/android_mobile_app.md`](./done/android_mobile_app.md) · [`../android_app/docs/prd.md`](../android_app/docs/prd.md) |
| **Android: Date Header, Detail Date Switching & Vitals Grid** | Epic 7 (Story 7.1) | Shared pinned `WatchDateHeader` + calendar picker across Today/Logs/MetricDetail and uniform 2×2 Today vitals cards | [`done/android_date_header_consistency.md`](./done/android_date_header_consistency.md) |
| **Android: Always-Available Watch Actions & Seamless Sync** | Epic 7 (`AD-014`, Story 7.2) | Unified `WatchScreen`, in-detail **"Measure Live"** (HR/SpO2/HRV/Stress), BLE-first pull-to-refresh, removed `StatusPill`/manual sync buttons, and sync diagnostics in Settings | [`done/android_watch_actions_always_available.md`](./done/android_watch_actions_always_available.md) |
| **Android: Low-Battery Alerts & Battery History Detail** | Epic 7 (Stories 7.3–7.4) | Configurable `5%–50%` low-battery notifications (`LowBatteryAlertEvaluator` + `WatchBatteryNotifier`) and tappable battery pill opening `MetricType.BATTERY` (`1D`/`7D`/`30D`) | [`../android_app/epics/done/epic-07-ui-polish-watch-controls-battery/README.md`](../android_app/epics/done/epic-07-ui-polish-watch-controls-battery/README.md) |
| **Android: Profile Switching, Creation & Core Profile Details** | `AD-016` | Multi-profile directory sync, MAC-scoped telemetry push, in-app profile switching/creation, offline-to-server linking, and Birth Year & Sex editing | [`done/android_profile_switching_and_details.md`](./done/android_profile_switching_and_details.md) |
| **Android: Merge Watch into Settings & Top-Right Profile Header** | `AD-024` | Moved **Profile + Watch + Settings** behind a tappable top-right profile avatar in `WatchTopBar` (Profile first, then Watch hardware, Sensor Settings, Battery Alerts, Server/App settings) and simplified `FloatingNavPill` to daily-use tabs (`Today`, `Workout`, `Logs`) | [`done/android_merge_watch_into_settings.md`](./done/android_merge_watch_into_settings.md) |
