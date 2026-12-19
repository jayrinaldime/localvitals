# Feature: Satellite Bluetooth Scanners (Remote BLE Proxies)

> **Status:** Planned (Primary Path: **ESP32 + ESPHome Active Bluetooth Proxy**; Optional Fallback: Pi Zero `ble_satellite`)  
> **Primary Implementation Plan (ESP32 ESPHome):** [`docs/ble_satellite/esp32_esphome_plan.md`](../docs/ble_satellite/esp32_esphome_plan.md)  
> **Standalone Pi Zero PRD & Design (Fallback):** [`docs/ble_satellite/prd.md`](../docs/ble_satellite/prd.md) · [`docs/ble_satellite/architectural_design.md`](../docs/ble_satellite/architectural_design.md)  
> **Target Component:** `core/` (`WatchBLEClient` pluggable `BleakClient` backend) + `sync_server/` (`aioesphomeapi` + `bleak-esphome` multi-proxy scanner pool) + ESP32 running stock ESPHome `bluetooth_proxy`

---

## Primary Path (Phase 1): ESP32 + ESPHome Active Bluetooth Proxy

- **Hardware:** `0..N` ESP32 boards running stock **ESPHome** (`framework: esp-idf`, `esp32_ble_tracker`, `bluetooth_proxy: active: true`, encrypted native API on port `6053`).
- **Why Primary:** Zero custom C++ firmware, zero SD card wear, built-in OTA updates, and **zero BLE protocol duplication**—`sync_server` connects over TCP (`aioesphomeapi` + `bleak-esphome`) and runs the existing Python `WatchBLEClient`, `SyncEngine`, and `WatchRepository` deduplication directly for `HK13_XXXX` and all future BLE devices (`D-022`).
- **Validation Gate:** Run a live `HK13_XXXX` test sync (especially `0xBC` BigData sleep/SpO2 packets) through a real ESP32 proxy to verify Wi-Fi/BLE coexistence stability before scaling to multiple rooms. If `0xBC` transfers ever prove unreliable over Wi-Fi, fall back to the standalone RAM-only Pi Zero `ble_satellite` architecture below.

---

## Standalone Pi Zero Alternative (`ble_satellite`, Optional Fallback)  
> **Related Specs:** [`sync_server/architectural_design.md`](../sync_server/architectural_design.md) · [`home_assistant_integration.md`](./home_assistant_integration.md) · [`device_digital_twin_architecture.md`](./device_digital_twin_architecture.md) · [`android_mobile_app.md`](./done/android_mobile_app.md)

---

## Problem Statement

Today, `sync_server` relies exclusively on the Linux home server's local Bluetooth adapter (`BLE_ADAPTER`). Because BLE range is typically limited to ~5–10 meters through walls and floors, the home server frequently cannot detect household watches (`HK13_XXXX`, etc.) or establish a reliable GATT connection when users are in other rooms away from the server. As a result, scheduled syncs and Home Assistant haptic commands (`find_device` / `vibrate`) fail until the user walks near the server.

---

## Goal

Extend reliable BLE coverage across the entire home by supporting **0 to N autonomous, lightweight satellite Bluetooth scanners** running natively (without Docker) on **Raspberry Pi Zero** nodes, covering **M watches across all server profiles**:

- **Independent, Opportunistic Syncing (No RSSI Routing Needed):** Every scanner (the main server's optional local BLE adapter and all `0..N` Pi Zero satellites) independently scans and attempts to connect/sync any target watch it can reach. If a watch is already connected to another scanner, it simply won't advertise until free—no centralized RSSI routing or distributed lock coordinator required.
- **Two-Layer Deduplication (Zero Disk Writes on Pi Zero):** Each Pi Zero keeps a tiny **in-memory (RAM-only)** rolling cache + retry outbox (~1–3 MB RAM, zero runtime SD-card writes) to send only locally-new deltas over HTTP, while the central `sync_server` performs cross-scanner deduplication via `WatchRepository` natural keys so zero duplicates ever enter the database.
- **MQTT Command Channel:** Main publishes the active watch list (`targets`) and broadcasts on-demand commands (`find_device`, `vibrate`, `sync_now`) over MQTT; whichever scanner can connect executes the command and replies with an `ack`.
- **Automated Deployment:** Updates to satellite code auto-deploy to all `N` Raspberry Pi Zero nodes via SSH fan-out from the existing self-hosted Linux x64 GitHub Actions runner.

---

## Architecture & Core Capabilities

### 1. Target Hardware & Native Deployment (No Docker)
- **Hardware:** **Raspberry Pi Zero** (Pi Zero W / Pi Zero 2 W, 512 MB RAM) running Raspberry Pi OS + BlueZ.
- **Runtime:** Native Python **`venv` + `systemd` service** (`ble-satellite.service`)—avoiding Docker's ~100–150 MB RAM overhead and extra SD-card write amplification.
- **Trimmed Dependency Footprint & Zero Runtime Disk I/O:** Split out (or make optional) `core`'s heavy analytics/ORM dependencies (`pandas`, `sqlalchemy`) so Pi Zero satellites only install **`bleak` + `paho-mqtt`** and use Python's stdlib (`urllib.request`, `hashlib`, in-memory `dict`/`deque`). All runtime cache, outbox, and logs stay strictly in RAM (stdout → volatile `journald`) to preserve the microSD card.
- **Minimal Per-Satellite Config:** Each Pi only needs a gitignored `.env` (`SCANNER_ID`, `SCANNER_ROOM`, `MQTT_HOST`, `SYNC_API_URL`, optional `WATCH_API_TOKEN`, optional `BLE_ADAPTER`). Adding or removing a satellite requires **zero config changes** on the central server.

### 2. Multi-Watch / Multi-Profile Discovery (`M` Watches × `N` Satellites)
- **Dynamic Target Broadcast (Zero Per-Pi Watch Config):** `sync_server` loads all actively assigned watches across every user profile (`_load_active_targets()`) along with any pending `desired_device_configs` and publishes them to a **retained MQTT topic** (`localvitals/satellites/targets`). Whenever a profile, watch, or desired config changes on the server, all `N` satellites update automatically.
- **Single-Pass Multi-Watch Passive Scanning:** Each satellite runs one passive BLE advertisement scan matching *all* target MACs simultaneously, reporting sightings (`{scanner_id, room, sightings: {device_mac: {rssi, last_seen_utc}}}`) so `sync_server` derives unified per-profile home presence (`ON` if *any* scanner saw the watch within the freshness window).

### 3. Split Control Plane (MQTT) & Data Plane (HTTP)
- **MQTT Control Plane (lightweight broadcast, presence & LWT):**
  - `localvitals/satellites/targets` *(retained, Main → All Satellites)*: Active watch list across all profiles + pending `desired_configs`.
  - `localvitals/satellites/<scanner_id>/status` *(retained + LWT, Satellite → Main)*: `online` / `offline` health & heartbeat.
  - `localvitals/satellites/<scanner_id>/presence` *(Satellite → Main)*: Passive scan sighting batches for unified HA home presence.
  - `localvitals/satellites/cmd` *(Main → All Satellites)*: Broadcast commands (`find_device`, `vibrate`, `sync_now`, `scan_now`). Whichever scanner can connect executes it; Main deduplicates `ok` acks by `request_id`.
  - `localvitals/satellites/<scanner_id>/ack` *(Satellite → Main)*: Command acknowledgement / error status.
- **HTTP Data Plane (direct delta upload to `sync_server` / backend):**
  - Satellites `POST` delta sync batches directly over HTTP (`POST /api/v1/satellites/ingest`, using Python stdlib `urllib.request` + optional `WATCH_API_TOKEN` Bearer auth).
  - Synchronous `200 OK` response returns `{inserted, updated, unchanged}` counts, giving the satellite's in-memory outbox explicit commit confirmation before clearing pending rows.

### 4. Two-Layer Deduplication (0 to N Satellites)
1. **Layer 1 — Satellite In-Memory Rolling Cache & Outbox (Zero SD-Card Writes):**
   - Each satellite maintains a profile-agnostic **RAM-only** hash map keyed by `(device_mac, domain, record_key)`, pruned to a rolling **7–14 day window** (< 3 MB RAM even for multiple watches).
   - After pulling full-day blocks from a watch, the satellite diffs against its in-memory cache and sends **only locally new or changed records** to the main server.
   - A bounded in-memory retry queue handles temporary Wi-Fi/server blips; if a Pi Zero reboots, its RAM cache simply warms up again on the next sync while Main deduplicates any re-sent watch rows cleanly (and the watch itself retains ~7 days of history).
2. **Layer 2 — Central `sync_server` Cross-Scanner Deduplication:**
   - Because any number of scanners (`local` + `0..N` satellites + Android app) may sync the same watch, `sync_server` resolves `device_mac → (user_id, assignment_id)` and runs every incoming batch through `WatchRepository`'s existing **natural-key idempotent upserts** (`D-003`, `D-018`).
   - Duplicates already received from another scanner are cleanly counted as `unchanged` with zero DB duplication.
   - `sync_server` recomputes `energy_scores_5m` and publishes updated Home Assistant MQTT states **only** for dates with `inserted + updated > 0`, recording `scanner_id` in `sync_runs` for diagnostics.

### 5. Graceful 0-to-N Operation
- **0 Satellites:** `sync_server` operates identically to today using its local host BLE adapter (`local`).
- **Hybrid (Local + 1..N Satellites):** Local adapter and all Pi Zeros each scan/sync independently (with small randomized schedule jitter to reduce simultaneous connect attempts); Main deduplicates all ingested data.
- **Proxy-Only (No Local Adapter):** `sync_server` can disable local BLE (`LOCAL_BLE_ENABLED=false`) and rely exclusively on remote satellites.

---

## Automated Deployment (GitHub Actions SSH Fan-Out)

- **Why SSH Fan-Out (No Runner on Pi Zero):** GitHub's self-hosted runner is a `.NET` binary that does not support ARMv6 (original Pi Zero W), consumes ~100–150 MB RAM idle on Pi Zero 2 W, and only dispatches a job to one matching runner per label.
- **Workflow (`.github/workflows/deploy-satellites.yml`):**
  - Runs on the existing `[self-hosted, linux, x64]` home-server runner (matching [`.github/workflows/deploy.yml`](../.github/workflows/deploy.yml)).
  - Triggers on pushes to `main` touching satellite or shared BLE protocol paths (plus `workflow_dispatch`).
  - Reads the `0..N` satellite SSH targets and deploy directory from GitHub Secrets / runner `.env` (never storing hostnames, IPs, or paths in the public repo).
  - Fans out over SSH to each Pi Zero to run `git fetch origin main && git reset --hard origin/main`, sync the lightweight Python `venv`, and restart `ble-satellite.service` via `systemd`, reporting per-satellite health status.

---

## Open Design Details (for future PRD)

- **HTTP Ingest Host:** Confirm whether `POST /api/v1/satellites/ingest` lives directly on `sync_server` (small local HTTP listener alongside the daemon so `sync_server` remains the sole telemetry DB writer) or on `web_dashboard` (reusing existing FastAPI + `WATCH_API_TOKEN` auth).
- **Target Pi Zero Model Compatibility:** Verify prebuilt wheel availability (`bleak`, `dbus-fast`, `paho-mqtt`) on ARMv6 (Pi Zero W) vs. ARM64/ARMv7 (Pi Zero 2 W) during packaging.
- **Future Extensibility:** Keep satellite watch targets typed (`device_type`) so future BLE devices (`device_digital_twin_architecture.md`) can be added without changing the MQTT/HTTP contract.
