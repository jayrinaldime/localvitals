# Architectural Design: Satellite BLE Scanners (`ble_satellite`)

> **Status:** Draft v1.1  
> **Date:** 2026-12-09  
> **PRD:** [`ble_satellite/prd.md`](./prd.md)  
> **Related Designs:** [`sync_server/architectural_design.md`](../sync_server/architectural_design.md) · [`architectural_design.md`](../architectural_design.md)

---

## 1. High-Level Architecture

`ble_satellite` runs as a lightweight, autonomous `asyncio` daemon natively on each Raspberry Pi Zero (`systemd` + `venv`, no Docker). There is **no centralized RSSI routing or distributed lock manager**: the main server (if local BLE is enabled) and all `0..N` satellites each independently scan and sync any target watch they can reach, while the central `sync_server` deduplicates all incoming data via `WatchRepository` natural keys.

Communication is split cleanly into:
- **MQTT Control Plane:** Retained `targets` broadcast (all server profiles' watches + pending `desired_configs`), LWT `status`, passive `presence` sightings, and broadcast `cmd` / `ack` for on-demand actions (`find_device`, `vibrate`, `sync_now`).
- **HTTP Data Plane:** Direct `POST /api/v1/satellites/ingest` delta uploads with synchronous `200 OK` DB commit confirmation for each satellite's **in-memory (RAM-only)** cache and retry queue (zero runtime SD-card writes).

```mermaid
flowchart LR
    subgraph Watches["Household Watches (M profiles)"]
        W1["Watch A (AA:BB:CC:DD:EE:FF)"]
        W2["Watch B (11:22:33:44:55:66)"]
    end

    subgraph Satellites["Raspberry Pi Zero Satellites (0..N, systemd)"]
        S1["ble_satellite #1 (Bedroom)\nAutonomous scan/sync + RAM cache/outbox"]
        S2["ble_satellite #2 (Living Room)\nAutonomous scan/sync + RAM cache/outbox"]
    end

    subgraph HomeServer["Main Linux Home Server (Docker)"]
        Broker["MQTT Broker (Mosquitto)"]
        Sync["sync_server (Optional Local BLE)\nTarget Publisher + Cmd Broadcaster\n+ HTTP Ingest & Dedup Engine"]
        DB[("watch_health.db\n(SQLite WAL / RDBMS)")]
        HA["Home Assistant"]
    end

    CI["GitHub Actions Runner (x64)\ndeploy-satellites.yml"]

    W1 <-->|BLE| S1
    W2 <-->|BLE| S2
    W1 -.->|Optional Local BLE| Sync
    S1 <-->|MQTT: targets, status, presence, cmd, ack| Broker
    S2 <-->|MQTT: targets, status, presence, cmd, ack| Broker
    S1 -->|HTTP POST /api/v1/satellites/ingest| Sync
    S2 -->|HTTP POST /api/v1/satellites/ingest| Sync
    Broker <--> Sync
    Broker <--> HA
    Sync -->|WatchRepository Idempotent Upserts| DB
    CI -.->|SSH Fan-Out: git pull + venv + systemctl restart| S1
    CI -.->|SSH Fan-Out: git pull + venv + systemctl restart| S2
```

---

## 2. Package Split & Module Layout

### 2.1 Keeping Pi Zero Dependencies Tiny
`core/pyproject.toml` currently requires `pandas` and `sqlalchemy`, which are unsuitable for a 512 MB Raspberry Pi Zero (especially ARMv6). To avoid duplicating BLE protocol code while keeping satellites featherweight:

- Make `pandas` and `sqlalchemy` optional in `core` (e.g., `core[full]` for `cli`, `web_dashboard`, `sync_server`) **or** extract a pure-Python `core_ble` workspace package containing only `core/protocol/*` and `core/ble/*`.
- **Satellite runtime dependencies:** `bleak`, `paho-mqtt`, and Python stdlib (`asyncio`, `urllib.request`, `json`, `gzip`, `hashlib`, `collections`). Zero database files or disk writes at runtime.

### 2.2 Directory Layout

```text
ble_satellite/
├── prd.md
├── architectural_design.md
├── pyproject.toml              # Minimal deps: core_ble (or core[ble]), paho-mqtt
├── .env.template               # SCANNER_ID, SCANNER_ROOM, MQTT_*, SYNC_API_URL, WATCH_API_TOKEN
├── deploy/
│   ├── ble-satellite.service   # systemd unit template
│   └── install.sh              # One-time Pi Zero bootstrap (venv + systemd enable)
├── src/ble_satellite/
│   ├── __init__.py
│   ├── config.py               # Stdlib env loader (zero pydantic overhead required)
│   ├── cache.py                # RAM-only rolling 7-14d record hash cache + bounded retry queue
│   ├── scanner.py              # Single-pass multi-watch passive BLE scanner + local-lock GATT ops
│   ├── mqtt_client.py          # paho-mqtt client: LWT status, targets/cmd sub, presence/ack pub
│   ├── http_uploader.py        # Stdlib urllib.request gzipped JSON POST + exponential backoff
│   ├── daemon.py               # Autonomous scan/sync loop (with jitter), cmd handler, outbox flusher
│   └── main.py                 # Entrypoint + structured logging + SIGTERM handling
└── tests/
    ├── test_cache.py
    ├── test_scanner.py
    ├── test_mqtt_client.py
    └── test_daemon.py
```

And minimal additions to `sync_server/src/sync_server/`:
- `satellite_mqtt.py` — Publishes retained `targets` (all profile watches + desired configs), subscribes to satellite `status`/`presence`/`ack`, broadcasts `cmd`, and deduplicates `ack` per `request_id` for HA.
- `ingest_api.py` — Lightweight HTTP ingest endpoint (`POST /api/v1/satellites/ingest`) running inside `sync_server` (preserving single-writer SQLite safety, reusing `WatchRepository` natural-key upserts + `WATCH_API_TOKEN` Bearer auth).

---

## 3. MQTT Control-Plane Specification (Commands & Responses)

Base namespace: `localvitals/satellites` (configurable via `SATELLITE_MQTT_PREFIX`).

### 3.1 Topic Matrix

| Topic | Direction | QoS | Retained | Purpose |
| --- | --- | --- | --- | --- |
| `localvitals/satellites/targets` | Main → All Satellites | 1 | **Yes** | Active watch list across all profiles + pending `desired_configs` |
| `localvitals/satellites/<scanner_id>/status` | Satellite → Main | 1 | **Yes** | Online metadata + LWT `offline` payload |
| `localvitals/satellites/<scanner_id>/presence` | Satellite → Main | 0 | No | Single-pass multi-watch passive BLE sightings (for unified HA presence) |
| `localvitals/satellites/cmd` | Main → All Satellites | 1 | No | Broadcast commands (`find_device`, `vibrate`, `sync_now`, `scan_now`) |
| `localvitals/satellites/<scanner_id>/cmd` | Main → One Satellite | 1 | No | Optional targeted debug command for a specific Pi |
| `localvitals/satellites/<scanner_id>/ack` | Satellite → Main | 1 | No | Structured command responses correlated by `request_id` |

---

### 3.2 Message Schemas & Examples

#### A. Target Watch Broadcast (`localvitals/satellites/targets`, Retained)
Published by `sync_server` on startup and whenever active watch assignments or `desired_device_configs` change. Satellites only receive `device_mac`, `device_type`, and desired sensor configs (never user/profile PII).

```json
{
  "schema_version": 1,
  "updated_at_utc": 1765287600,
  "scan_interval_sec": 300,
  "scan_timeout_sec": 18,
  "sync_interval_sec": 1800,
  "watches": [
    {
      "device_mac": "AA:BB:CC:DD:EE:FF",
      "device_name": "HK13_XXXX",
      "device_type": "qcwireless_hk13",
      "mfr_id": 4660,
      "desired_configs": {
        "hr": { "enabled": true, "interval_min": 5 },
        "spo2": { "enabled": true },
        "stress": { "enabled": true },
        "hrv": { "enabled": true }
      }
    },
    {
      "device_mac": "11:22:33:44:55:66",
      "device_name": "HK13_YYYY",
      "device_type": "qcwireless_hk13",
      "mfr_id": 4660,
      "desired_configs": null
    }
  ]
}
```

#### B. Satellite Status & LWT (`localvitals/satellites/<scanner_id>/status`, Retained)
- **Online:**
```json
{
  "status": "online",
  "scanner_id": "pi-bedroom",
  "room": "Bedroom",
  "version": "0.1.0",
  "adapter": "hci0",
  "started_at_utc": 1765280000,
  "pending_outbox_batches": 0
}
```
- **Offline (MQTT LWT or clean shutdown):**
```json
{
  "status": "offline",
  "scanner_id": "pi-bedroom",
  "room": "Bedroom"
}
```

#### C. Passive Multi-Watch Presence Report (`localvitals/satellites/<scanner_id>/presence`)
Published after each single-pass passive scan. Main marks a watch's HA `presence` sensor `ON` if *any* scanner (local or satellite) reported it within `PRESENCE_FRESHNESS_SEC`.

```json
{
  "scanner_id": "pi-bedroom",
  "room": "Bedroom",
  "scanned_at_utc": 1765287900,
  "scan_duration_ms": 18040,
  "sightings": {
    "AA:BB:CC:DD:EE:FF": {
      "rssi": -62,
      "last_seen_utc": 1765287898,
      "adv_name": "HK13_XXXX"
    }
  }
}
```

---

### 3.3 Broadcast Commands (`localvitals/satellites/cmd`)

Every command includes a UUID `request_id`, `cmd`, `issued_at_utc`, and `timeout_sec` so stale queued messages are ignored. All online satellites (and Main's local BLE adapter, if enabled) receive the command and attempt to connect if they can see `device_mac`; whichever connects first executes it.

#### 1. `find_device` — Trigger Watch Find Vibration (`0x50`)
```json
{
  "request_id": "1a2b3c4d-5e6f-4789-abcd-ef0123456789",
  "cmd": "find_device",
  "issued_at_utc": 1765288300,
  "timeout_sec": 30,
  "device_mac": "AA:BB:CC:DD:EE:FF"
}
```

#### 2. `vibrate` — Trigger Notification Vibration (`0x72` with `0x50` Fallback)
```json
{
  "request_id": "2b3c4d5e-6f70-489a-bcde-f01234567890",
  "cmd": "vibrate",
  "issued_at_utc": 1765288400,
  "timeout_sec": 30,
  "device_mac": "AA:BB:CC:DD:EE:FF",
  "mode": "notify",
  "title": "Home Assistant",
  "message": "Laundry finished"
}
```

#### 3. `sync_now` — Trigger Immediate On-Demand Sync
```json
{
  "request_id": "9f1c2e3a-4b5d-4e6f-8a9b-0c1d2e3f4a5b",
  "cmd": "sync_now",
  "issued_at_utc": 1765288200,
  "timeout_sec": 120,
  "device_mac": "AA:BB:CC:DD:EE:FF",
  "lookback_days": 1,
  "domains": [
    "battery",
    "configs",
    "daily_summary",
    "activity_15m",
    "hr_5m",
    "sleep",
    "spo2",
    "stress",
    "hrv"
  ]
}
```
*(If `device_mac` is omitted or `null`, each satellite syncs whichever target watches it currently detects.)*

#### 4. `scan_now` — Immediate Passive Presence Refresh
```json
{
  "request_id": "3c4d5e6f-7081-49ab-cdef-012345678901",
  "cmd": "scan_now",
  "issued_at_utc": 1765288500,
  "timeout_sec": 30,
  "scan_timeout_sec": 15
}
```

---

### 3.4 Satellite Responses (`localvitals/satellites/<scanner_id>/ack`)

Possible `status` values:
- `ok`: Command succeeded (for `sync_now`, watch pulled AND HTTP ingest returned `200 OK`, or 0 new local deltas existed).
- `out_of_range`: Watch was not reachable (out of range or already connected to another scanner).
- `busy`: Satellite's own BLE adapter is currently mid-GATT session.
- `ble_error`: GATT error mid-transfer.
- `upload_failed`: Watch sync succeeded and delta is queued in the satellite's in-memory retry queue, awaiting HTTP retry.
- `expired`: Command `issued_at_utc + timeout_sec` had already elapsed before receipt.

#### Example `ack` for `vibrate` / `find_device`:
```json
{
  "request_id": "2b3c4d5e-6f70-489a-bcde-f01234567890",
  "scanner_id": "pi-bedroom",
  "room": "Bedroom",
  "cmd": "vibrate",
  "device_mac": "AA:BB:CC:DD:EE:FF",
  "status": "ok",
  "completed_at_utc": 1765288406,
  "duration_ms": 5920,
  "error": null
}
```

#### Example `ack` for `sync_now`:
```json
{
  "request_id": "9f1c2e3a-4b5d-4e6f-8a9b-0c1d2e3f4a5b",
  "scanner_id": "pi-bedroom",
  "room": "Bedroom",
  "cmd": "sync_now",
  "device_mac": "AA:BB:CC:DD:EE:FF",
  "status": "ok",
  "completed_at_utc": 1765288224,
  "duration_ms": 23800,
  "batch_id": "b7e2c1d0-1111-4222-8333-444455556666",
  "records_pulled": 312,
  "records_new_local": 14,
  "http_status": 200,
  "domain_errors": {},
  "error": null
}
```

**Main Ack Deduplication:** For broadcast commands (`find_device`, `vibrate`), Main tracks pending `request_id`s in memory:
- The **first** `status == "ok"` ack immediately emits the single Home Assistant `command_ack` event (so HA TTS fires once).
- If **all** online scanners (plus local) report `out_of_range` / error (or `timeout_sec` expires with no `ok`), Main emits a single `out_of_range` / `error` ack to HA.

---

## 4. HTTP Data-Plane Specification (`POST /api/v1/satellites/ingest`)

### 4.1 Request
- **Endpoint:** `POST http://<main-host>:<port>/api/v1/satellites/ingest`
- **Headers:**
  - `Authorization: Bearer <WATCH_API_TOKEN>` *(when configured)*
  - `Content-Type: application/json`
  - `Content-Encoding: gzip` *(optional, supported by server)*
- **Body (Delta Batch — only locally new/changed records):**
```json
{
  "schema_version": 1,
  "batch_id": "b7e2c1d0-1111-4222-8333-444455556666",
  "request_id": null,
  "scanner_id": "pi-bedroom",
  "room": "Bedroom",
  "device_mac": "AA:BB:CC:DD:EE:FF",
  "synced_at_utc": 1765288220,
  "tz_offset_min": 540,
  "device_info": {
    "name": "HK13_XXXX",
    "firmware_rev": "HK13_1.00.10_260902",
    "hardware_rev": "HK13_V1.0"
  },
  "domains": {
    "battery": [
      { "measured_ts_utc": 1765288210, "level_pct": 82, "is_charging": false }
    ],
    "configs": {
      "hr": { "enabled": true, "interval_min": 5 },
      "spo2": { "enabled": true },
      "stress": { "enabled": true },
      "hrv": { "enabled": true }
    },
    "daily_summary": [
      { "local_date": "2026-12-09", "steps": 6420, "calories_kcal": 245, "distance_m": 4810 }
    ],
    "activity_15m": [
      { "local_date": "2026-12-09", "slot_index": 88, "steps": 310, "calories_kcal": 12, "distance_m": 230 }
    ],
    "hr_5m": [
      { "local_date": "2026-12-09", "slot_index": 264, "bpm": 68 },
      { "local_date": "2026-12-09", "slot_index": 265, "bpm": 71 }
    ],
    "sleep": [],
    "spo2": [],
    "stress": [
      { "local_date": "2026-12-09", "slot_index": 44, "stress": 28 }
    ],
    "hrv": [
      { "local_date": "2026-12-09", "slot_index": 44, "hrv_ms": 54 }
    ]
  }
}
```
*(Note: `request_id` is `null` for autonomous scheduled syncs and populated for `sync_now` commands.)*

### 4.2 Response (`200 OK`)
Returned **only after** `sync_server` commits the transaction to `watch_health.db`:

```json
{
  "status": "committed",
  "batch_id": "b7e2c1d0-1111-4222-8333-444455556666",
  "run_id": 412,
  "device_mac": "AA:BB:CC:DD:EE:FF",
  "user_id": 1,
  "domain_stats": {
    "battery": { "inserted": 1, "updated": 0, "unchanged": 0 },
    "hr_5m": { "inserted": 2, "updated": 0, "unchanged": 0 },
    "activity_15m": { "inserted": 1, "updated": 0, "unchanged": 0 },
    "stress": { "inserted": 0, "updated": 0, "unchanged": 1 },
    "hrv": { "inserted": 1, "updated": 0, "unchanged": 0 }
  },
  "affected_dates": ["2026-12-09"],
  "energy_recomputed": true
}
```

| HTTP Code | Meaning | Satellite Outbox Behavior |
| --- | --- | --- |
| `200 OK` | Committed (or duplicate `batch_id` already committed — idempotent) | Update in-memory hash map and pop batch from RAM outbox |
| `400` / `422` | Malformed payload | Log error, quarantine batch (do not infinite-retry) |
| `401` | Invalid/missing `WATCH_API_TOKEN` | Log error, retry with long backoff |
| `404` | `device_mac` has no active assignment / unknown watch | Quarantine batch, log warning |
| `500` / `503` / network error | Main temporarily unavailable or DB busy | Keep in bounded RAM outbox, retry with exponential backoff (`15s → 30s → 60s → 5m`) |

---

## 5. End-to-End Interaction Flows

### 5.1 Autonomous Multi-Scanner Sync & Cross-Scanner Deduplication

```mermaid
sequenceDiagram
    participant W as Watch (AA:BB:CC:DD:EE:FF)
    participant S1 as Pi Zero #1 (Bedroom)
    participant S2 as Pi Zero #2 (Living Room)
    participant Main as sync_server (Main)
    participant DB as watch_health.db

    Note over S1,Main: 08:00 — User in Bedroom (S1 syncs autonomously)
    S1->>W: Connect GATT -> sync clock -> pull domains -> Disconnect
    S1->>S1: Diff against RAM cache -> 14 new rows -> enqueue in memory
    S1->>Main: HTTP POST /api/v1/satellites/ingest (14 rows)
    Main->>DB: WatchRepository natural-key upserts (inserted=14, unchanged=0)
    Main->>DB: Recompute energy_scores_5m + publish HA MQTT update
    Main-->>S1: HTTP 200 OK
    S1->>S1: Update RAM cache & pop outbox queue

    Note over S2,Main: 08:30 — User walks to Living Room (S2 syncs autonomously)
    S2->>W: Connect GATT -> sync clock -> pull domains -> Disconnect
    S2->>S2: Diff against S2's local cache -> 18 locally-new rows (14 overlap + 4 fresh)
    S2->>Main: HTTP POST /api/v1/satellites/ingest (18 rows)
    Main->>DB: WatchRepository natural-key upserts (inserted=4, unchanged=14)
    Main->>DB: Recompute energy_scores_5m + publish HA MQTT update
    Main-->>S2: HTTP 200 OK {inserted:4, unchanged:14}
    S2->>S2: Commit S2 local cache & clear outbox
```

### 5.2 Broadcast On-Demand `vibrate` + Deduplicated HA Ack

```mermaid
sequenceDiagram
    participant HA as Home Assistant
    participant Main as sync_server
    participant MQTT as MQTT Broker
    participant S1 as Pi Zero #1 (Out of range)
    participant S2 as Pi Zero #2 (Near Watch)
    participant W as Watch

    HA->>Main: MQTT watch/<profile>/cmd/vibrate
    Main->>MQTT: Broadcast localvitals/satellites/cmd {request_id, cmd:"vibrate"}
    MQTT-->>S1: Deliver cmd
    MQTT-->>S2: Deliver cmd
    S2->>W: Connect GATT -> 0x72 vibration -> Disconnect
    S2->>MQTT: Publish ack {request_id, status:"ok", room:"Living Room"}
    MQTT-->>Main: First "ok" ack for request_id
    Main-->>HA: Publish watch/<profile>/event/command_ack {status:"ok", room:"Living Room"}
    S1->>MQTT: Publish ack {request_id, status:"out_of_range"}
    MQTT-->>Main: Ignored (request_id already resolved)
```

---

## 6. Two-Layer Deduplication & Zero-Disk Pi Zero Memory Model

### 6.1 Satellite In-Memory Cache & Outbox (`cache.py`)
To eliminate microSD card wear on the Raspberry Pi Zero, `ble_satellite` performs **zero runtime disk writes** (no SQLite files, no heartbeat files, no log files—stdout logs go to `journald`, which can run with `Storage=volatile`):

- **Rolling Record Hash Map (`dict[tuple[str, str, str], tuple[bytes, str]]`):**
  - Maps `(device_mac, domain, record_key) → (blake2b_16b_digest, observed_date)`.
  - Even with 5 watches × 14 days (~38,000 entries), total memory footprint is **< 3 MB RAM**.
  - Pruned periodically in memory (`observed_date < today - 14 days`).
- **Bounded In-Memory Outbox (`collections.deque`, max e.g. `50` batches):**
  - Holds unsent delta batches (`batch_id`, `device_mac`, `payload_bytes`, `retry_count`, `next_retry_utc`) during temporary Wi-Fi or server outages (~1–2 MB RAM max).
  - **Commit atomicity:** The RAM hash map is updated **only after** `POST /api/v1/satellites/ingest` returns `200 OK`, at which point the batch is popped from the outbox.
  - **Reboot resilience:** If a Pi Zero loses power or reboots, its RAM cache starts empty; on the next sync it sends the watch's rolling buffer (~7 days kept in watch flash) and Main's `WatchRepository` deduplicates everything seamlessly with zero data loss.

### 6.2 Central Cross-Scanner Deduplication (`sync_server`)
When `POST /api/v1/satellites/ingest` receives a batch from *any* of `0..N` satellites:
1. Resolve active `(user_id, assignment_id)` from `device_mac` via `WatchRepository`.
2. Execute the same per-domain natural-key upsert methods used by `SyncEngine` (`upsert_hr_5m`, `upsert_activity_15m`, `upsert_sleep_sessions`, `upsert_spo2_hourly`, `upsert_stress_30m`, `upsert_hrv_30m`, `upsert_battery_reading`, etc.).
3. Every duplicate row already delivered by another satellite (or by the local host adapter / Android app) is automatically counted as `unchanged`.
4. If `configs` confirms pending `desired_device_configs` were applied, stamp `applied_utc` and republish retained `targets`.
5. Only if `sum(inserted + updated) > 0` does Main recompute `energy_scores_5m` for `affected_dates` and publish refreshed Home Assistant MQTT states.

---

## 7. Local BLE Locking & Schedule Jitter

- Each satellite (and Main's local adapter, if enabled) only needs a **single local `asyncio.Lock`** so its own BlueZ adapter never overlaps a passive scan and a GATT connection.
- Each satellite applies a small deterministic/random jitter (e.g., `±0–120s` offset on its 30-min sync interval) so multiple Pis in overlapping rooms rarely attempt to connect to the same watch at the exact same second.
- If two scanners *do* try simultaneously, the watch accepts only one GATT connection; the second scanner gets a normal connect timeout / `not_found`, logs it cleanly, and moves on.

---

## 8. Pi Zero `systemd` & Automated SSH Fan-Out Deployment

### 8.1 `systemd` Service (`ble_satellite/deploy/ble-satellite.service`)
- Runs as a dedicated non-root user in the `bluetooth` group (no `root` required for BlueZ D-Bus BLE operations).
- `Restart=on-failure`, `RestartSec=10`, `EnvironmentFile=<deploy-dir>/ble_satellite/.env`.
- Recommended Pi Zero OS tweak (documented in `install.sh`): set `Storage=volatile` in `/etc/systemd/journald.conf` so systemd logs also stay strictly in RAM.

### 8.2 GitHub Actions Workflow (`.github/workflows/deploy-satellites.yml`)
- **Runner:** Existing `[self-hosted, linux, x64]` home-server runner (zero `.NET` runner overhead on Pi Zeros).
- **Triggers:**
  - `push` to `main` on paths: `ble_satellite/**`, `core/src/core/protocol/**`, `core/src/core/ble/**`, `.github/workflows/deploy-satellites.yml`.
  - `workflow_dispatch` (optional `target_scanner` input to deploy a single Pi).
- **Secrets / Runner `.env` (never in tracked repo files):**
  - `SATELLITE_SSH_TARGETS`: newline- or comma-separated list of `<user>@<host>:<deploy-dir>` entries.
  - `SATELLITE_SSH_KEY` (or runner's local `~/.ssh/` key authorized on each Pi Zero).
- **Per-Satellite Update Script (executed over SSH):**
  1. `cd <deploy-dir> && git fetch origin main && git reset --hard origin/main`
  2. Sync lightweight `venv` dependencies (`pip install --no-deps -e ...` / `uv pip sync` if `pyproject.toml` changed)
  3. `sudo systemctl restart ble-satellite.service`
  4. Verify `systemctl is-active --quiet ble-satellite.service`
