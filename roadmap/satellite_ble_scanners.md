# Feature: Satellite Bluetooth Scanners (Remote BLE Proxies)

> **Status:** Planned  
> **Target Component:** `core/` (`core.ble` transport abstraction) + `sync_server/` (multi-scanner coordinator) + optional remote proxy firmware/agent  
> **Related Specs:** [`sync_server/architectural_design.md`](../sync_server/architectural_design.md) · [`home_assistant_integration.md`](./home_assistant_integration.md) · [`android_mobile_app.md`](./done/android_mobile_app.md)

---

## Problem Statement

Today, `sync_server` relies exclusively on the Linux home server's local Bluetooth adapter (`BLE_ADAPTER`). Because BLE range is typically limited to ~5–10 meters through walls and floors, the home server frequently cannot detect `HK13_XXXX` or establish a reliable GATT connection when the watch is being worn in other rooms away from the server's physical location. As a result, scheduled syncs and Home Assistant haptic commands (`find_device` / `vibrate`) fail until the user walks near the server.

---

## Goal

Extend reliable BLE coverage across the entire home by adding **satellite Bluetooth scanners (remote BLE proxies)**—modeled after **Home Assistant's remote BLE / ESPHome Bluetooth Proxy** architecture. Whichever satellite node can currently reach `HK13_XXXX` with the strongest signal automatically handles presence detection, incremental watch data syncs, and on-demand BLE commands, while all data still lands in the single central database with zero duplicates.

---

## Planned Capabilities

1. **Multi-Scanner Presence Aggregation:**
   - Continuously aggregate passive BLE advertisements (MAC `AA:BB:CC:DD:EE:FF` / Manufacturer Data `0x1234`) across the local host adapter (optional) and all configured remote satellite scanners.
   - Track per-scanner `(rssi, last_seen_utc)` and derive unified home presence (`ON` if *any* scanner sees the watch within the freshness window).
   - Identify the **nearest scanner / room** (highest recent RSSI) and expose it in MQTT attributes / Home Assistant sensors (enabling room-aware TTS and automations in [`home_assistant_integration.md`](./home_assistant_integration.md)).

2. **Automatic Best-RSSI Sync & Command Routing:**
   - When a scheduled sync or on-demand command (`find_device`, `vibrate`, future `sync_now` or live measurement) runs, `sync_server` selects the satellite with the strongest recent RSSI to `HK13_XXXX` and routes the active GATT session through it.
   - **Automatic Fallback:** If the top-ranked scanner fails to connect (e.g., the user moved to another room), automatically retry through the next-best scanner that recently observed the watch.
   - **Event-Driven Opportunistic Sync:** If a scheduled sync was missed while out of range, trigger a catch-up sync as soon as *any* satellite detects the watch coming back into range (respecting a minimum cooldown).

3. **Centralized Single-Flight Locking & Zero-Duplication:**
   - Keep a single global BLE arbitration lock in `sync_server` so two satellites never attempt to connect to `HK13_XXXX` at the same time (the watch stops advertising while connected to a central).
   - Persist all synced records through the existing `core` `SyncEngine` and SQLAlchemy schema-enforced deduplication, optionally recording `scanner_id` in `sync_runs` for diagnostics.

4. **Satellite Health & Graceful Degradation:**
   - Monitor online/offline status, last heartbeat, and connection success rate for each satellite scanner (with optional Home Assistant MQTT Discovery diagnostic entities).
   - Operate seamlessly with **zero local BLE adapter** (proxy-only home server) or **hybrid** (local host adapter + remote satellites).

---

## Target Hardware & Primary Architecture

- **Primary Satellite Hardware:** Existing **Raspberry Pi / Linux nodes** (running BlueZ + Docker or `systemd`), placed in rooms away from the main home server.
- **Why This Fits Well:** Linux satellites can run the existing `core` Python stack (`bleak`, `WatchBLEClient`, `resolve_ble_adapter` by MAC) directly on ARM64/ARMv7/x64 with already-verified support for `HK13_XXXX`'s 16-byte command channel (`6e40fff0`) and variable-length `0xBC` BigData transfers (`de5bf728`).
- **Future Extensibility:** Keep the central coordinator interface backend-agnostic so **ESPHome ESP32 active Bluetooth proxies** (`aioesphomeapi`) can optionally be added later alongside Linux satellites.

---

## Satellite Coordination Patterns (Linux / Raspberry Pi)

| Pattern | How It Works | Pros | Cons / Trade-offs |
| --- | --- | --- | --- |
| **Option A: Coordinator-Driven Satellite Workers (Recommended)** | Each Raspberry Pi runs a lightweight satellite agent (`sync_server` satellite mode or `ble_satellite` worker) over local BlueZ. Satellites report passive scan sightings (`scanner_id`, `room`, `rssi`, `last_seen_utc`) to the central coordinator over MQTT or HTTP. When a sync or command is due, the coordinator picks the best-RSSI satellite and dispatches the job; the satellite runs `core` BLE ops locally and returns the parsed sync batch / command ack to the central server to commit into the single DB. | Proven `WatchBLEClient` reliability locally over BlueZ (no Wi-Fi jitter during `0xBC` multi-packet transfers); zero direct DB access needed on satellites; easy to scale across existing MQTT broker. | Satellites need the lightweight `core` BLE/protocol package installed (easily shipped as a small multi-arch Docker image or `uv` venv). |
| **Option B: Thin Remote GATT Proxy** | Satellites only forward passive advertisements and proxy raw GATT read/write/notify calls over LAN to the central `sync_server`. | Minimal logic on satellites; aligns closely with how ESPHome proxies work. | More sensitive to Wi-Fi latency/drops during multi-packet `0xBC` notifications; requires building a custom remote `BleakClient` proxy protocol. |

---

## Open Design Questions (for future PRD)

- **Coordinator ↔ Satellite Transport:** Use the **existing MQTT broker** (already deployed for Home Assistant, zero new ports/auth needed, natural LWT offline detection) vs. a lightweight **HTTP/WebSocket API** on `sync_server` / `web_dashboard`?
- **Sync Payload Handoff (Option A):** Should satellites return structured domain batches (JSON) for the central `sync_server` to upsert via `core.db` (keeping SQLite writes strictly single-writer on the central server), or write to a shared RDBMS (e.g., PostgreSQL)?
- **Packaging & Deployment on Raspberry Pi:** Ship a multi-arch (`linux/arm64`, `linux/arm/v7`, `linux/amd64`) Docker image (using host `/var/run/dbus` + `network_mode: host`, matching `sync_server`) vs. a lightweight `systemd` + `uv` service.
- **Scanner Configuration:** Static per-satellite `.env` (`SCANNER_ID`, `SCANNER_ROOM`, `BLE_ADAPTER`, `MQTT_HOST`) so adding a new Raspberry Pi requires zero config changes on the central server (auto-registered via heartbeat/announcement).
- **Optional ESPHome Proxy Support Later:** Keep the coordinator's scanner registry abstract enough that ESPHome ESP32 proxies can be plugged in later without changing sync scheduling or HA MQTT discovery.
