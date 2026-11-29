# Product Requirements Document (PRD): Watch Home Sync Server (`sync-server`)

> **Status:** Implemented v1.0  
> **Date:** 2026-11-29  
> **Parent Project:** [`watch-ble-tools`](../prd.md) (`HK13_XXXX` local-first BLE companion)  
> **Target Deployment:** Docker container on local Linux home server (BlueZ / D-Bus BLE + existing Home Assistant & MQTT broker)  
> **Data Store:** Shared SQLAlchemy database (`data/watch_health.db` SQLite WAL or external `WATCH_DB_URL`)

---

## 1. Problem Statement & Vision

The official QWatch Pro Android app only runs full health syncs in the foreground and introduces unwanted telemetry (Baidu LBS, 6-hour QCWireless reporting). Meanwhile, `watch-ble-tools` (`watchctl`) already implements offline, zero-telemetry BLE syncing and storage, but requires manual execution.

**Vision:** Run an always-on, **Dockerized background sync server** (`sync_server/`) on the user's home server that:
1. Passively detects when `HK13_XXXX` (`AA:BB:CC:DD:EE:FF`) is within BLE range ("at home").
2. Automatically syncs all watch health data every 30 minutes while home.
3. Publishes watch states and battery alerts (**low battery** and **full charge**) to the home server's **MQTT broker** for **Home Assistant**.

---

## 2. Core Features

### 2.1 Home Presence Detection (Every 10 Minutes — Passive BLE Scan Only)
- Run a **passive BLE scan** every **10 minutes** (configurable, default `10m`, scan window `15–20s`) looking for `HK13_XXXX` by static MAC `AA:BB:CC:DD:EE:FF` and/or manufacturer data `0x1234:fee7aabbccddeeff`.
- **Zero GATT connections** during presence checks to avoid draining watch battery.
- Track presence state (`home` / `away`), last-seen timestamp, and RSSI.
- *(Operational note: `HK13_XXXX` stops advertising while connected to a phone, so the watch should remain disconnected from QWatch Pro for reliable detection.)*

### 2.2 Automatic Health Data Sync (Every 30 Minutes — When Home)
- Every **30 minutes** (configurable, default `30m`), if the watch is in range, run a full non-destructive incremental sync via `SyncEngine` (`watchctl sync`):
  - **Clock & timezone sync** (`0x01`)
  - **Battery % & charging state** (`0x03`) + low-battery evaluation
  - **Health history:** 5-min Heart Rate (`0x15`), 15-min Activity & Daily Totals (`0x43`/`0x48`), Sleep/Naps (`0x27`/`0x3E`), Hourly/Manual SpO2 (`0x2A`/`0x49`), 30-min Stress (`0x37`), 30-min HRV (`0x39`)
  - **Energy Score (`BodyBattery`)** recomputation
- **Immediate catch-up retry after missed/failed syncs:** If a scheduled sync is skipped (watch away) or fails, the daemon marks the sync as missed and immediately wakes the sync loop as soon as a subsequent presence check detects the watch (`detected=True`), rather than waiting another full 30-minute interval.
- **No separate wear-detection or charging-state BLE jobs:**
  - **Charging state** is read automatically on every 30-minute sync (`0x03` → `battery_readings`).
  - **Wear state** is derived offline from synced `heart_rate_5m` (combined with `charging == 0`), eliminating live PPG (`0x69`) battery drain.
- **Watch Config Reconciliation (Future handoff with `watch-viz`):**
  - Watch sensor settings (`0x16` HR, `0x2C` SpO2, `0x36` Stress, `0x38` HRV) are managed in the `watch-viz` UI ([`roadmap/web_dashboard_watch_config.md`](../roadmap/web_dashboard_watch_config.md)). When pending config changes exist in the shared DB, `sync-server` pushes them to the watch on the next sync connection.

### 2.3 MQTT & Home Assistant Notifications / Sensors
- Connect to the existing **MQTT broker** on the home server (configured via env vars: host, port, username/password, base topic, TLS option).
- Support **Home Assistant MQTT Discovery** (retained config + state topics) so all entities auto-appear in Home Assistant under a single `HK13_XXXX` device.
- All sensor and alert states are derived from the 10-minute passive BLE scan or synced DB data (no extra BLE polling):

| Entity | HA Type | States / Value | Data Source & Trigger Logic |
| --- | --- | --- | --- |
| **Watch Detected** (`presence`) | `binary_sensor` | `ON` (detected / home) / `OFF` (undetected / away) | 10-min passive BLE scan (`HK13_XXXX` MAC / mfr data); publishes RSSI as attribute/sensor. |
| **Watch Worn** (`worn`) | `binary_sensor` | `ON` (worn) / `OFF` (not worn) | Derived from latest synced `heart_rate_5m` (`0x15`, valid BPM in recent slots) and `charging == 0`. |
| **Watch Charging** (`charging`) | `binary_sensor` | `ON` / `OFF` | Synced `0x03` (`battery_readings.charging`). |
| **Low Battery** (`low_battery`) | `binary_sensor` | `ON` / `OFF` | `battery_pct <= 10` (configurable) and `charging == 0`; clears when charging or above threshold. |
| **Full Charge** (`full_charge`) | `binary_sensor` | `ON` / `OFF` | `battery_pct == 100` and `charging == 1`; clears when unplugged (`charging == 0`). |
| **Sleep Detected** (`sleep_detected`) | `binary_sensor` | `ON` / `OFF` | Derived from synced `sleep_sessions` / `sleep_segments` (`0x27`/`0x3E`), with latest sleep/nap session summary (start, end, duration, stages) as attributes. |
| **Activity Detected** (`activity_detected`) | `binary_sensor` | `ON` / `OFF` | Derived from latest synced `activity_15m` (`0x43`) / `daily_activity_summary` (`0x48`) (e.g., steps above configurable threshold in the most recent 15-min slot or step delta since last sync), with steps/calories/distance as attributes. |
| **Battery Level** (`battery`) | `sensor` | `0–100 %` | Synced `0x03` (`battery_readings.battery_pct`). |
| **Latest Heart Rate** (`heart_rate`) | `sensor` | `bpm` | Most recent valid sample from `heart_rate_5m` (`0x15`) or `point_measurements` (with measurement timestamp as attribute). |
| **Latest Stress** (`stress`) | `sensor` | `0–100` | Most recent valid sample from `stress_30m` (`0x37`) (with stress zone & timestamp as attributes). |
| **Latest Blood Oxygen** (`spo2`) | `sensor` | `0–100 %` | Most recent valid sample from `spo2_hourly` (`0x2A`, min/max as attributes) or `point_measurements` (`0x49`). |
| **Signal Strength** (`rssi`) | `sensor` | `dBm` | Latest passive BLE scan RSSI (marked unavailable when undetected). |
| **Last Sync** (`last_sync`) | `sensor` | ISO-8601 timestamp + status | Latest `sync_runs` record (`success` / `partial` / `failed`). |

#### Home Assistant → Watch Commands (MQTT Subscriptions)
`sync-server` subscribes to MQTT command topics (auto-discovered as Home Assistant `button` entities) and executes them over BLE using the shared single-flight BLE lock:

| Command Entity | HA Type | BLE Action | Notes / Home Assistant Automation Flow |
| --- | --- | --- | --- |
| **Find Device** (`find_device`) | `button` | `0x50 [0x55, 0xAA]` (`watchctl find`) | Connects and triggers the watch's Find Device vibration pattern to help locate the watch. |
| **Notify / Vibrate** (`vibrate`) | `button` (also accepts JSON payload on command topic) | `0x72` notification vibration (`supportNotification=true` on `HK13_XXXX`) with `0x50` fallback | Lets Home Assistant tap/buzz the user's wrist to get attention before playing a follow-up **Text-to-Speech (TTS)** announcement. Publishes a completion/ack payload (`ok` / `out_of_range` / `error` + timestamp) back to MQTT so HA automations can sequence the delayed TTS cleanly. |

### 2.4 Containerization (`Dockerfile` + `docker-compose.yml`)
- Package `sync-server` (reusing `core/src/core/`) into a lightweight Python Docker image ([`sync_server/Dockerfile`](./Dockerfile)) and `watch-viz` into a multi-stage Node + Python image ([`web_dashboard/Dockerfile`](../web_dashboard/Dockerfile)).
- Unified [`sync_server/docker-compose.yml`](./docker-compose.yml) runs **both** `watch-sync-server` (with `network_mode: host` + `/var/run/dbus:/var/run/dbus:ro` for Linux BlueZ) and `watch-viz` (exposed on port `8765`, default `WATCH_VIZ_PORT`), sharing the persistent `../data:/app/data` SQLite WAL database (`watch_health.db`) or external `WATCH_DB_URL`.
- All runtime settings (watch MAC, intervals, battery thresholds, MQTT credentials, `WATCH_VIZ_PORT`, timezone) configurable via environment variables / `.env`.
- Graceful shutdown (`SIGTERM`/`SIGINT`), structured logging, and Docker healthchecks for both services.

### 2.5 Reliability & Data Hygiene
- Single-flight BLE lock so a presence scan and a 30-minute sync never collide on the Bluetooth adapter.
- Automatic retry with bounded backoff on transient BlueZ/GATT errors.
- Optional daily `watchctl verify` integrity check and SQLite online backup.

---

## 3. Non-Goals / Explicitly Excluded
- Zero cloud telemetry (no QCWireless, Baidu, or Azure connections).
- No fabricated metrics (no One-Key fake SpO2/Fatigue).
- No unsupported `HK13_XXXX` hardware features (BP, ECG, GPS, auto workout recognition).
- No persistent 24/7 GATT connection (uses clean connect → sync → disconnect cycles for reliability and watch battery life).
- No separate live PPG (`0x69`) wear-probe cron job.
