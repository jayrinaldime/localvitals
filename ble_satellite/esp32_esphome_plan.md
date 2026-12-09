# Implementation Plan: ESP32 + ESPHome Active Bluetooth Proxy

> **Status:** Planned (Primary Path — Phase 1)  
> **Date:** 2026-12-09  
> **Target Components:** `core/src/core/ble/transport.py` · `sync_server/` · `scripts/` · ESP32 running stock ESPHome  
> **Related Docs:** [`roadmap/satellite_ble_scanners.md`](../roadmap/satellite_ble_scanners.md) · [`ble_satellite/prd.md`](./prd.md) · [`ble_satellite/architectural_design.md`](./architectural_design.md)

---

## 1. Objective

Extend `sync_server` to support **0 to N ESP32 boards running stock ESPHome Active Bluetooth Proxy** alongside (or instead of) the main server's local BlueZ adapter:

- **Zero custom C++ firmware** and **zero SD card wear** on satellites.
- **Zero BLE protocol duplication:** All `HK13_XXXX` parsing (`0x01`, `0x03`, `0x15`, `0x27` BigData sleep, `0x37`, `0x39`, `0x43`, `0x50`, `0x72`, `desired_configs`) and future `D-022` devices remain in Python `core/` on `sync_server`.
- **Automatic multi-profile / multi-watch coverage:** Each ESP32 streams passive BLE advertisements for *all* nearby watches over encrypted TCP (`:6053`) to `sync_server`, and `sync_server` writes directly to `watch_health.db` via `WatchRepository` (existing natural-key deduplication).

---

## 2. ESP32 Firmware Setup (Stock ESPHome)

### Option A — 1-Click Browser Install (Fastest for Initial Test)
1. Connect the ESP32 via USB and open `https://esphome.io/projects/?type=bluetooth` in Chrome.
2. Click **Connect → Install Bluetooth Proxy** and join it to the home Wi-Fi.

### Option B — Custom ESPHome YAML (Recommended for `esp-idf` Stability & Encrypted API)
```yaml
esphome:
  name: ble-proxy-room1

esp32:
  board: esp32dev
  framework:
    type: esp-idf          # Lower RAM usage & better BLE/Wi-Fi coexistence than Arduino

wifi:
  ssid: !secret wifi_ssid
  password: !secret wifi_password

api:
  encryption:
    key: !secret api_key   # Encrypted native API on TCP port 6053

ota:
  - platform: esphome      # Wireless firmware updates

esp32_ble_tracker:
  scan_parameters:
    active: false          # Passive scanning only (no extra watch battery drain)

bluetooth_proxy:
  active: true             # Enables GATT connections for sync, find_device, vibrate
```

*(Keep real Wi-Fi credentials, host IPs, and `api_key` strictly in gitignored ESPHome `secrets.yaml` and `.env` files.)*

---

## 3. Implementation Phases

### Phase 1 — Live Hardware Validation Spike (`scripts/test_esphome_proxy.py`)
Before touching `sync_server` daemon loops, verify `HK13_XXXX` works reliably through a real ESP32 proxy over Wi-Fi:
1. Add a small standalone test script `scripts/test_esphome_proxy.py` using `aioesphomeapi` + `bleak-esphome`.
2. Connect to a single ESP32 proxy (`--host`, `--port 6053`, `--api-key`, `--mac AA:BB:CC:DD:EE:FF`).
3. Verify four milestones on real hardware:
   - [ ] **Passive advertisement stream:** Detects `HK13_XXXX` MAC + RSSI over TCP without opening GATT.
   - [ ] **16-byte command channel (`6e40fff0`):** Reads `0x03` battery level & charging state and executes `0x50` `find_device`.
   - [ ] **BigData bulk channel (`de5bf728` / `0xBC`):** Pulls `0x27` sleep and `0x2A` hourly SpO2 with **zero dropped chunks / CRC mismatches**.
   - [ ] **Multi-day soak:** Runs 3 consecutive incremental syncs cleanly with clean GATT disconnects.

> **Validation Gate:** If `0xBC` BigData transfers pass reliably over Wi-Fi, proceed to Phases 2–4. If a specific Wi-Fi ESP32 board drops packets under Wi-Fi/BLE radio contention, evaluate an Ethernet ESP32 (e.g., WT32-ETH01 / Olimex) or fall back to the RAM-only Pi Zero `ble_satellite` architecture in [`ble_satellite/prd.md`](./prd.md).

---

### Phase 2 — Pluggable `BleakClient` Backend in `core`
- **File:** `core/src/core/ble/transport.py` (`WatchBLEClient`)
- Allow passing an optional `client_factory` (or pre-resolved `BLEDevice` + `backend` class such as `ESPHomeClient`) into `WatchBLEClient.__init__`.
- Default behavior (`client_factory=None`) remains 100% identical to local BlueZ `BleakClient`.
- Zero changes required to `core/protocol/*`, `core/ble/framer.py`, `SyncEngine`, or `WatchRepository`.

---

### Phase 3 — Multi-Proxy Pool in `sync_server`
- **Dependencies (`sync_server/pyproject.toml`):** Pin `aioesphomeapi` and `bleak-esphome`.
- **Configuration (`sync_server/src/sync_server/config.py` + `.env.template`):**
  - `ESPHOME_PROXIES`: Optional comma-separated list of `<room_or_id>@<host>:6053:<api_key>` (default empty = `0` proxies).
  - `LOCAL_BLE_ENABLED`: Boolean (default `true`; set `false` for proxy-only servers without a local Bluetooth dongle).
- **Proxy Manager (`sync_server/src/sync_server/esphome_proxy.py`):**
  - Maintains persistent `APIClient` TCP connections with automatic reconnect to each configured ESP32 proxy (`0..N`).
  - Subscribes to `subscribe_bluetooth_le_raw_advertisements` on each proxy to continuously track `(scanner_id, room, rssi, last_seen_utc)` for every active profile watch (`_load_active_targets()`).
  - Exposes a unified `BLEOperations` interface combining optional local BlueZ + `0..N` ESP32 proxies:
    - **Presence:** Watch is `home` (`ON`) if *any* scanner (local or proxy) observed it within the freshness window (whole-home presence only; room-level BLE tracking is left to Home Assistant natively over the same ESPHome proxies — see [`roadmap/home_assistant_integration.md`](../roadmap/home_assistant_integration.md)).
    - **Sync & On-Demand Commands (`find_device`, `vibrate`):** Attempt connection via available scanners/proxies that can reach `device_mac` (trying proxies that saw the watch / local adapter); `WatchRepository` handles all deduplication centrally.
    - **Parallel Multi-Room Syncs:** Each ESP32 has its own BLE radio (supporting up to 3 concurrent GATT slots), allowing multiple profiles' watches in different rooms to sync concurrently without blocking each other.

---

### Phase 4 — Testing, Docker Verification & Rollout
1. **Unit Tests (`sync_server/tests/test_esphome_proxy.py` + `core/tests/`):**
   - `0` proxies configured → existing local BlueZ behavior passes with zero regressions.
   - `1..N` mocked ESP32 proxies → presence aggregation across multiple profiles, proxy disconnect/reconnect recovery, `sync`/`find_device`/`vibrate` execution, and zero duplicate rows in `watch_health.db`.
2. **Docker Build Check:** Verify `sync_server/Dockerfile` builds cleanly with `aioesphomeapi` + `bleak-esphome` (including Cython/wheel availability on Linux x64).
3. **Production Rollout:** Add the ESP32 proxy entry to the home server's gitignored `.env`, deploy via existing `.github/workflows/deploy.yml`, and monitor 24h sync success rate.
