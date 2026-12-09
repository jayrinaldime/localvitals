# Product Requirements Document (PRD): Satellite BLE Scanners (`ble_satellite`)

> **Status:** Draft v1.1  
> **Date:** 2026-12-09  
> **Parent Project:** [`LocalVitals`](../prd.md) (`sync_server` + `core`)  
> **Target Hardware:** 0 to N **Raspberry Pi Zero** nodes (Pi Zero W / Pi Zero 2 W, 512 MB RAM, BlueZ) — **native `systemd`, no Docker**  
> **Related Specs:** [`ble_satellite/architectural_design.md`](./architectural_design.md) · [`sync_server/prd.md`](../sync_server/prd.md) · [`roadmap/satellite_ble_scanners.md`](../roadmap/satellite_ble_scanners.md)

---

## 1. Problem Statement & Vision

`sync_server` currently relies on a single local Bluetooth adapter (`BLE_ADAPTER`) on the main Linux home server. Because BLE range is typically 5–10 meters through walls and floors, household watches (`HK13_XXXX` and future profiles' wearables) frequently drop out of range when worn in other rooms, causing missed 30-minute health syncs and failed Home Assistant haptic alerts (`find_device`, `vibrate`).

**Vision:** Extend LocalVitals across the entire home with **0 to N autonomous, lightweight Raspberry Pi Zero satellite scanners** covering **all watches across all server profiles**:

1. **Zero-Docker, Zero-Disk-Write Pi Zero Footprint:** Runs natively via `systemd` + a minimal Python `venv` (`bleak` + `paho-mqtt` + stdlib `urllib.request`), with zero heavy analytics/ORM dependencies (`pandas`, `sqlalchemy`) and **zero runtime SD-card writes** (cache, retry outbox, and logs stay strictly in RAM).
2. **Simple Autonomous Syncing (No Complex RSSI Routing):** Both the main server (if local BLE is enabled) and every satellite independently scan and attempt to connect/sync any target watch they can reach. If a scanner can connect, it syncs and uploads; if another scanner already holds the watch's BLE connection, the connect attempt simply times out cleanly and retries on the next cycle.
3. **Dynamic Multi-Profile / Multi-Watch Support:** Satellites automatically receive the active watch list (and any pending desired sensor configs) for *all* profiles from `sync_server` over MQTT—zero per-Pi watch configuration.
4. **Split Control & Data Planes:** **MQTT** handles target broadcasts, on-demand commands (`find_device`, `vibrate`, `sync_now`), passive presence sightings, and LWT online/offline status; **HTTP POST** handles synced health delta uploads with synchronous `200 OK` database commit confirmation.
5. **Two-Layer Deduplication (0 to N Scanners):** Each Pi Zero keeps a tiny **in-memory** rolling 7–14 day hash cache + retry queue (~1–3 MB RAM) to send only locally-new deltas, while `sync_server` runs cross-scanner deduplication via `WatchRepository` natural keys so zero duplicates ever enter `watch_health.db`.
6. **Automated Multi-Pi Deployment:** Updates to satellite or BLE protocol code on `main` automatically deploy to all `N` Pi Zeros via SSH fan-out from the existing `[self-hosted, linux, x64]` GitHub Actions runner.

---

## 2. Core Requirements

### 2.1 Native Raspberry Pi Zero Runtime (No Docker, Zero Runtime Disk Writes)
- Deploy as a lightweight Python package (`ble_satellite/`) managed by `systemd` (`ble-satellite.service`) on Raspberry Pi OS with BlueZ.
- Split or isolate `core`'s BLE protocol & transport layer so satellites install **only** `bleak`, `paho-mqtt`, and Python stdlib (`urllib.request`, `json`, `gzip`, `hashlib`)—never `pandas` or `sqlalchemy`.
- Keep per-satellite configuration to a single gitignored `.env` (`SCANNER_ID`, `SCANNER_ROOM`, `MQTT_HOST`, `SYNC_API_URL`, optional `WATCH_API_TOKEN`, optional `BLE_ADAPTER`).
- **Zero runtime SD-card writes:** No local database files, no heartbeat files, and no log files written to disk; all runtime state lives in RAM and logs emit to `stdout`/`stderr` (compatible with volatile `journald` / read-only rootfs).
- Support graceful `SIGTERM`/`SIGINT` shutdown.

### 2.2 Dynamic Multi-Watch / Multi-Profile Discovery (`M` Watches × `N` Satellites)
- `sync_server` dynamically loads all actively assigned watches across every user profile (`_load_active_targets()`) plus any pending `desired_device_configs` and publishes them to a **retained MQTT topic** (`localvitals/satellites/targets`).
- Adding, reassigning, or archiving a watch or profile on the server automatically updates every connected satellite with zero manual edits or restarts.
- Each satellite runs **one passive BLE scan** per cycle matching *all* active target MACs simultaneously (zero GATT connections during presence checks), publishing sightings (`rssi`, `last_seen_utc`) so `sync_server` maintains unified per-profile home presence (`ON` if *any* scanner saw the watch within the freshness window).

### 2.3 Independent Opportunistic Syncing & Broadcast Commands
- **Autonomous Periodic Syncing (No RSSI Routing):**
  - Each satellite runs its own local periodic sync loop (default `30m`, with small randomized jitter so multiple Pis don't collide in lockstep) plus catch-up sync when a previously unseen watch appears in its passive scan.
  - Each satellite maintains a **single local BLE lock** so its own BlueZ adapter performs one scan or GATT connection at a time.
  - If a watch is already connected to another scanner (local host or another Pi), BLE naturally prevents a second connection—the scanner treats `not_found` / connect timeout as a normal skip and moves on to the next watch.
  - Watches in different rooms naturally sync **in parallel** across different satellites with zero central lock coordination.
- **Broadcast On-Demand Commands (MQTT):**
  - When Home Assistant or the Web/Skill API triggers `find_device`, `vibrate`, or `sync_now`, Main broadcasts the command to `localvitals/satellites/cmd` (and runs it locally if `LOCAL_BLE_ENABLED=true`).
  - Every scanner that can reach `device_mac` tries to connect; the first scanner to connect executes the command and publishes `ack` (`status: "ok"`). Main deduplicates acks by `request_id` so Home Assistant triggers follow-up TTS exactly once.
- **0-to-N Seamless Degradation:**
  - `0` satellites: `sync_server` runs identically to today using its local BLE adapter.
  - `1..N` satellites + local adapter: all operate independently; Main deduplicates all ingested data.
  - Proxy-only (`LOCAL_BLE_ENABLED=false`): `sync_server` operates with zero local Bluetooth hardware.

### 2.4 Supported Main → Satellite MQTT Commands

| Command (`cmd`) | Triggered By | Satellite BLE Action | Expected Response |
| --- | --- | --- | --- |
| `sync_now` | Manual sync trigger (Web / Skill / HA) | Connect to `device_mac` (or all detected targets if omitted), pull domains, diff local cache, `POST` delta via HTTP, disconnect | MQTT `ack` (`ok` / `out_of_range` / `busy` / `ble_error` / `upload_failed`) |
| `find_device` | Home Assistant `button` or Web/Skill `/api/v1/device/find` | Connect to `device_mac`, send `0x50 [0x55, 0xAA]`, disconnect | MQTT `ack` (`ok` / `out_of_range` / `busy` / `ble_error`) |
| `vibrate` | Home Assistant `button` / TTS automation | Connect to `device_mac`, send `0x72` notification vibration (with `0x50` fallback), disconnect | MQTT `ack` (`ok` / `out_of_range` / `busy` / `ble_error`) so HA triggers follow-up TTS once |
| `scan_now` | Optional presence refresh | Run an immediate passive multi-watch BLE scan and publish fresh `presence` sightings | MQTT `ack` (`ok`) + fresh `presence` message |

### 2.5 Two-Layer Deduplication & In-Memory Outbox
1. **Layer 1 — Satellite In-Memory Cache & Retry Queue (RAM-Only):**
   - Stores a lightweight, profile-agnostic hash map in RAM keyed by `(device_mac, domain, record_key)` with a rolling **7–14 day retention window** (< 3 MB RAM, zero disk writes).
   - After pulling full-day blocks from a watch, the satellite filters out records unchanged since its last sync and builds a compact JSON delta batch (`batch_id`).
   - Holds the batch in a bounded in-memory retry queue during HTTP upload; only updates its in-memory cache and drops the batch upon receiving HTTP `200 OK` from Main. If the server or Wi-Fi is temporarily unreachable, it retries automatically with exponential backoff. If the Pi Zero reboots, its RAM cache warms back up on the next sync with zero data loss (the watch retains ~7 days of history and Main deduplicates any re-sent records).
2. **Layer 2 — Central `sync_server` Cross-Scanner Deduplication:**
   - Because any combination of `local` + `0..N` satellites (and the Android app) may sync the same watch, Main resolves `device_mac → (user_id, assignment_id)` and ingests every batch through `WatchRepository`'s existing natural-key idempotent upserts (`D-003`, `D-018`).
   - Records already received from another scanner are cleanly counted as `unchanged` (zero DB duplicates).
   - Main recomputes `energy_scores_5m` and publishes updated Home Assistant MQTT snapshots **only** for dates with `inserted + updated > 0`, and records `scanner_id` in `sync_runs`.

### 2.6 Automated Deployment (SSH Fan-Out via GitHub Actions)
- Add a path-filtered workflow (`.github/workflows/deploy-satellites.yml`) running on the existing `[self-hosted, linux, x64]` home-server runner.
- Triggers on pushes to `main` touching `ble_satellite/**` or shared BLE protocol files (plus manual `workflow_dispatch`).
- Reads the list of `0..N` Pi Zero SSH targets and deploy paths strictly from GitHub Secrets / runner `.env` (never committed to git).
- Updates each Pi Zero over SSH (`git fetch origin main && git reset --hard origin/main`, lightweight `venv` sync, `sudo systemctl restart ble-satellite`) and reports per-node success/failure.

---

## 3. Non-Goals & Constraints

- **No Centralized RSSI Routing or Distributed Lock Manager:** Every scanner independently attempts to connect and sync; the central server is the sole deduplication authority.
- **Zero Runtime Disk Writes on Raspberry Pi Zero:** All cache, retry queue, and heartbeat state remain strictly in RAM (only code deploys write to the SD card).
- **No GitHub Actions Runner on Raspberry Pi Zero:** Avoids `.NET` ARMv6 incompatibility and 100–150 MB idle RAM overhead.
- **No Direct Central DB Access from Satellites:** Only the central server writes to `watch_health.db` (preserving single-writer SQLite safety).
- **No User/Profile PII on Satellites:** Satellites only track `device_mac` and raw/parsed watch telemetry; user ownership is resolved exclusively on the central server.
- **Public Repository Safety (`AGENTS.md` Rule 7):** Zero real MACs, watch names, Pi hostnames, IPs, SSH keys, or server paths in tracked files.

---

## 4. Acceptance Criteria

1. With **0 satellites** configured, `sync_server` continues operating identically with its local BLE adapter and zero regressions to existing tests.
2. With **1..N satellites** online (and optional local adapter), every scanner receives the active watch list for all server profiles automatically over MQTT, independently syncs watches it can reach, and uploads deltas via HTTP.
3. Syncing the same watch from both `local` and Satellite A (or Satellite A and Satellite B) results in **0 duplicate rows** in `watch_health.db`, with already-stored rows reported as `unchanged` on Main.
4. Broadcasting `find_device` or `vibrate` over MQTT executes on whichever scanner connects first and triggers at most **one** Home Assistant `command_ack` per `request_id`.
5. When a satellite loses connectivity to Main during/after a watch sync, the delta batch stays in its bounded in-memory retry queue and commits cleanly once HTTP connectivity returns, with **zero runtime writes** to the Pi Zero's SD card.
6. Pushing a change to `ble_satellite/` on `main` triggers `.github/workflows/deploy-satellites.yml` on the x64 runner and updates all configured Pi Zeros over SSH.
