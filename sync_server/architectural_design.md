# Architectural Design: Watch Home Sync Server (`sync-server`)

> **Status:** Design Approved — Ready for Implementation  
> **Date:** 2026-11-29  
> **PRD:** [`sync_server/prd.md`](./prd.md)  
> **Parent Package:** [`core/src/core/`](../core/src/core/) (`watch-ble-tools`)

---

## 1. High-Level Architecture

`sync-server` runs as a single-process, `asyncio`-based Python daemon inside a Docker container on the user's Linux home server. It reuses `core` directly (BLE transport, `SyncEngine`, SQLAlchemy ORM models, and DB verifier) with **zero duplicated protocol or schema code**.

```mermaid
flowchart LR
    Watch["HK13_XXXX Watch (BLE)"] <-->|BlueZ / D-Bus| BLE["BLE Ops + Single-Flight Lock"]
    BLE --> Daemon["WatchSyncDaemon (asyncio)"]
    Daemon -->|SyncEngine| DB[("watch_health.db (SQLite WAL / RDBMS)")]
    DB -->|StateEvaluator| Daemon
    Daemon <-->|paho-mqtt| Broker["Home Server MQTT Broker"]
    Broker <-->|MQTT Discovery & Commands| HA["Home Assistant (Dashboards, Alerts, TTS)"]
```

---

## 2. Module Layout

```text
sync_server/
├── prd.md
├── architectural_design.md
├── README.md
├── Dockerfile
├── docker-compose.yml
├── .env.template
├── src/sync_server/
│   ├── __init__.py
│   ├── config.py           # Pydantic v2 environment-driven settings
│   ├── ble_ops.py          # Passive scan, SyncEngine wrapper, Find/Vibrate BLE commands
│   ├── state_evaluator.py  # Pure DB-to-snapshot evaluator (worn, battery, HR, Stress, SpO2, Sleep, Activity)
│   ├── mqtt_bridge.py      # paho-mqtt client, HA MQTT Discovery, state publishing, command subscriptions
│   ├── daemon.py           # Async scheduler, single-flight BLE lock, daily DB verify/backup, graceful shutdown
│   └── main.py             # Entrypoint & structured logging setup
└── tests/
    ├── test_state_evaluator.py
    ├── test_mqtt_bridge.py
    └── test_daemon.py
```

---

## 3. Core Component Design

### 3.1 Single-Flight BLE Arbitration (`daemon.py`)
Linux BlueZ adapters behave best when scanning and GATT connections are serialized. `WatchSyncDaemon` owns a single `asyncio.Lock` (`_ble_lock`) acquired by:
1. **Presence Scan Loop (every `10m`):** Passive `BleakScanner` for `SCAN_TIMEOUT_SEC` (default `18s`, configurable up to `120s`, exiting immediately upon detection; matching MAC `AA:BB:CC:DD:EE:FF`, name, or manufacturer data `0x1234:fee7aabbccddeeff`). Never opens a GATT connection. Sets `_first_presence_done` after the initial scan and triggers `_sync_wakeup` whenever `detected=True` while `_sync_missed` is set.
2. **Sync Loop (every `30m`, with immediate missed-sync catch-up):** Waits for `_first_presence_done` on startup, then runs every `SYNC_INTERVAL_SEC` (default `30m`). Re-checks `_last_presence` inside `_ble_lock` so a sync never runs right after an away presence scan. Opens `WatchBLEClient` (`20s` GATT connect timeout + 1 retry), executes `SyncEngine.sync()`, recomputes Energy Score, closes GATT cleanly, then evaluates DB state and publishes all MQTT sensors. If a sync is skipped (away) or fails, `_sync_missed` is set so the next `detected=True` presence scan wakes `_sync_loop` immediately.
3. **On-Demand MQTT Commands (`find_device`, `vibrate`):** Queued behind `_ble_lock` so a Home Assistant button press never collides with an active scan or sync. Immediately publishes a JSON ack to `<base_topic>/event/command_ack` so Home Assistant can trigger delayed TTS.

### 3.2 Pure Offline State Evaluation (`state_evaluator.py`)
All biometric and derived states are computed **offline from SQLAlchemy tables** after each sync (and on startup):

- **Battery & Alerts (`battery_readings`):**
  - `battery_pct = latest.level_pct`, `is_charging = bool(latest.is_charging)`
  - `low_battery = (battery_pct <= LOW_BATTERY_PCT) and (not is_charging)`
  - `full_charge = (battery_pct == 100) and is_charging`
- **Watch Worn (`heart_rate_5m` + `battery_readings`):**
  - `worn = (not is_charging) and (latest_hr_ts_utc is not None) and ((now_utc - latest_hr_ts_utc) <= WORN_MAX_AGE_MIN * 60)`
  - Default `WORN_MAX_AGE_MIN = 40` (comfortably spans a 30-min sync cadence + 10-min HR interval).
- **Latest Biometrics:**
  - **Heart Rate:** Most recent row across `heart_rate_5m` and `point_measurements(metric_type='hr')`.
  - **Stress:** Most recent row in `stress_30m` (`<30` relaxed, `30–59` normal, `60–79` medium, `>=80` high).
  - **SpO2:** Most recent row in `spo2_hourly` (exposing `max_spo2` as primary value and `min_spo2`/`max_spo2` as attributes) or newer `point_measurements(metric_type='spo2')`.
- **Sleep Detected (`sleep_sessions`):**
  - `sleep_detected = True` if the most recent sleep/nap session ended within `SLEEP_RECENT_WINDOW_MIN` (default `45 min`) or spans `now_utc`. Attributes always include latest session start/end, total/deep/light/rem/awake minutes, and `is_nap`.
- **Activity Detected (`activity_15m` + `daily_activity_summary`):**
  - `activity_detected = True` if the latest `activity_15m` bucket within `ACTIVITY_RECENT_WINDOW_MIN` (default `45 min`) has `steps >= ACTIVITY_STEP_THRESHOLD` (default `20`). Attributes include recent slot steps/calories/distance and today's totals.

### 3.3 MQTT Topics & Home Assistant Discovery (`mqtt_bridge.py`)
Base topic default: `watch/hk13_xxxx` (configurable via `MQTT_BASE_TOPIC`).
Device identifier in HA Discovery: `hk13_xxxx` (`HK13_XXXX Smartwatch`).

- **Availability (LWT):** `<base>/availability` (`online` / `offline`, retained)
- **Published State Topics (retained):**
  - `<base>/presence/state` (`ON` / `OFF`) & `<base>/presence/attributes` (`{rssi, last_seen_utc, address}`)
  - `<base>/rssi/state` (integer dBm or `None`)
  - `<base>/worn/state` (`ON` / `OFF`) & `<base>/worn/attributes`
  - `<base>/charging/state` (`ON` / `OFF`)
  - `<base>/low_battery/state` (`ON` / `OFF`)
  - `<base>/full_charge/state` (`ON` / `OFF`)
  - `<base>/battery/state` (`0–100`)
  - `<base>/heart_rate/state` (`bpm`) & `<base>/heart_rate/attributes`
  - `<base>/stress/state` (`0–100`) & `<base>/stress/attributes`
  - `<base>/spo2/state` (`0–100`) & `<base>/spo2/attributes`
  - `<base>/sleep_detected/state` (`ON` / `OFF`) & `<base>/sleep_detected/attributes`
  - `<base>/activity_detected/state` (`ON` / `OFF`) & `<base>/activity_detected/attributes`
  - `<base>/last_sync/state` (ISO-8601 UTC) & `<base>/last_sync/attributes` (`{status, run_id, error}`)
- **Subscribed Command Topics (Home Assistant `button` entities):**
  - `<base>/cmd/find_device` → triggers `0x50 [0x55, 0xAA]`
  - `<base>/cmd/vibrate` → triggers watch vibration (`0x72` notification push when `mode="notify"` or `0x50` when `mode="find"` / fallback)
- **Command Acknowledgment Topic (non-retained event):**
  - `<base>/event/command_ack` → `{"command": "vibrate", "status": "ok"|"out_of_range"|"error", "mode": "...", "timestamp_utc": ..., "detail": "..."}`

### 3.4 Watch Vibration Protocol (`0x72` vs `0x50`)
- **`0x50 [0x55, 0xAA]` (`CMD_FIND_DEVICE`):** Hardware-verified on `HK13_XXXX`. Always vibrates strongly and auto-stops.
- **`0x72` (`CMD_NOTIFICATION_PUSH`):** Verified from decompiled `V6/n.java` (`[msg_type, total_pkts, pkt_idx, utf8_bytes[:11]]`), with `supportNotification=true` on `HK13_XXXX`.
- Default `VIBRATE_MODE=notify` tries `0x72` first and falls back to `0x50` on error (or can be set directly to `find` via env var or JSON payload `{"mode": "find"}`).

### 3.5 Docker Containerization on Linux Home Server
- Base image: `python:3.12-slim` (multi-stage or `uv`-installed lockfile build).
- Installs only runtime system libraries needed by `bleak` / D-Bus (`dbus`).
- `docker-compose.yml` configures:
  - `network_mode: host` (required for host BlueZ D-Bus + local MQTT broker access)
  - Volume `/var/run/dbus:/var/run/dbus:ro`
  - Volume `../data:/app/data` (shared `watch_health.db` + backups)
  - `restart: unless-stopped`
  - File-based heartbeat healthcheck (`/tmp/watch_sync_heartbeat` updated every loop tick).
