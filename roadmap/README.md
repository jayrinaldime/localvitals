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
- **Android Companion App (`android_app/`):** Offline-first Native Kotlin + Jetpack Compose + Room companion app with bidirectional server sync (`D-020`), direct `HK13_XXXX` BLE sync + live measurements + sensor settings, Home Wi-Fi BLE handoff (`BleHandoffController`), Today dashboard + 7 Level-2 interactive scrub charts, and Obtainium GitHub Releases CI/CD.
- **AI Health Skill (`skills/watch-health/`):** Grounded health insights (factoring in profile age/sex and body weight/height/BMI trends) and remote watch/body-log actions via the `web_dashboard` HTTP API (`WATCH_API_URL` / `WATCH_API_TOKEN` / `WATCH_PROFILE_SLUG` + `--user`, `D-014`, `D-015`, `D-018`, `D-019`).
- **CLI (`cli/`):** `watchctl` for database migration (`db migrate`), profile/device management (`profile`, `device`), body weight/height logs (`body weight|height`), manual BLE sync, live measurements, sensor config, and user-scoped offline queries (`--user`).

---

## Planned Features

| Feature | Status | Summary | Spec |
| --- | --- | --- | --- |
| **Satellite Bluetooth Scanners (Remote BLE Proxies)** | Planned | Distributed Raspberry Pi / Linux BLE satellites (extensible to ESPHome) that extend home coverage and automatically route presence, syncs, and commands via the nearest scanner | [`satellite_ble_scanners.md`](./satellite_ble_scanners.md) |
| **Deeper Home Assistant Integration** | Exploratory | Expand MQTT entities (Energy Score, HRV, anomalies), HA→watch commands (`sync_now`, live measurements, haptic patterns), automation blueprints, and room-level BLE presence | [`home_assistant_integration.md`](./home_assistant_integration.md) |
| **Gym & Workout Tracking + AI Planning** | Planned | Mobile live HR workouts, per-machine sets/reps/weight & PR tracking, web dashboard sync & plan builder, and AI/skill-generated workout plans | [`gym_workout_tracking.md`](./gym_workout_tracking.md) |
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
| **Android: Date Header, Vital Detail Date Switching & Vitals Grid** | Planned | Pin & unify the date stepper in Today and Logs, add date switching inside vital detail views (`MetricDetailScreen`), and enforce uniform width/height on the 4 Today vitals cards | [`android_date_header_consistency.md`](./android_date_header_consistency.md) |
| **Android: Always-Available Watch Actions & Seamless Sync** | Planned | Keep `Find Watch`, `Live Measurements`, and sensor settings always available on `WatchScreen`, add live measurements inside Heart Rate/SpO2/HRV detail views, unify Today/Logs pull-to-refresh (Watch BLE → Server), remove redundant manual sync buttons and the persistent top-right `StatusPill` (moving sync diagnostics to Settings) | [`android_watch_actions_always_available.md`](./android_watch_actions_always_available.md) |
| **Android: Configurable Low-Battery Watch Notifications** | Planned | Allow users to set a custom low-battery percentage threshold (`5%–50%`) and send a local Android notification (once per discharge cycle, auto-dismissed on charge) advising them to charge soon | [`android_low_battery_notifications.md`](./android_low_battery_notifications.md) |
| **Android: Watch Battery History Detail View** | Planned | Make the battery indicator on `WatchScreen` tappable to open a vitals-style `MetricDetailScreen` (`MetricType.BATTERY`) plotting battery level (`0–100%`) and charging state over time (`1D`/`7D`/`30D`) | [`android_battery_history_detail.md`](./android_battery_history_detail.md) |
| **Android: Profile Switching, Creation & Core Profile Details** | Planned | Sync all server profiles into Room for in-app profile switching (scoped to each profile's data and assigned watches), allow creating new profiles from Settings, and add Birth Year & Sex editing parity | [`android_profile_switching_and_details.md`](./android_profile_switching_and_details.md) |

---

## Completed (`done/`)

| Feature | Decision | Summary | Spec |
| --- | --- | --- | --- |
| **Web Dashboard: Watch Config Settings UI** | `D-013` | View/edit desired watch sensor settings (`0x16`/`0x2C`/`0x36`/`0x38`) in `web_dashboard` with `sync_server` desired-vs-actual DB handoff | [`done/web_dashboard_watch_config.md`](./done/web_dashboard_watch_config.md) |
| **Remote API Support for `watch-health` Skill** | `D-014` | Query health data and trigger actions via the backend HTTP API instead of direct DB access, keeping the skill DB-agnostic and remote-capable | [`done/watch_health_skill_remote_api.md`](./done/watch_health_skill_remote_api.md) |
| **Web Dashboard Auto-Refresh (Active-Tab Freshness)** | `D-016` | Change-aware active-tab & focus catch-up polling (`GET /api/v1/version`, default 20m, configurable `Off`/`15m`/`20m`/`30m`), midnight rollover, and form draft protection | [`done/web_dashboard_auto_refresh.md`](./done/web_dashboard_auto_refresh.md) |
| **Multi-User Profiles & User-Owned Health Data** | `D-018` | `v2` user-owned ORM schema + ORM copy/swap migration (`watchctl db migrate`), overlap-aware multi-watch merging, BLE `0xFF` reset & `>1d` history probe, profile/watch management UI & CLI, dynamic multi-user `sync_server` + per-profile HA MQTT, and `watch-health` `WATCH_PROFILE_SLUG` / `--user` | [`done/user_profiles_and_device_ownership.md`](./done/user_profiles_and_device_ownership.md) |
| **Android Mobile Companion App** | `D-020` | Offline-first Kotlin/Compose/Room app with bidirectional server sync, away-from-home `HK13_XXXX` BLE sync & watch control, Home Wi-Fi handoff, Today dashboard + 7 interactive metric detail charts, and Obtainium GitHub Releases CI/CD | [`done/android_mobile_app.md`](./done/android_mobile_app.md) · [`../android_app/docs/prd.md`](../android_app/docs/prd.md) |
