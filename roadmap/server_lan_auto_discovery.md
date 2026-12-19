# Feature: Home Server Auto-Discovery (mDNS / DNS-SD & LAN Discovery)

> **Status:** Planned (Implementation plan: [`epics/epic-22-server-lan-auto-discovery/README.md`](../epics/epic-22-server-lan-auto-discovery/README.md))  
> **Target Component:** `sync_server/` (mDNS / LAN announcer) + `android_app/` (`NsdManager` onboarding & settings picker) + `ble_satellite/` (Pi Zero auto-discovery for HTTP ingest & MQTT) + optional `web_dashboard/` (QR pairing)  
> **Related Specs:** [`android_app/docs/prd.md`](../android_app/docs/prd.md) · [`sync_server/architectural_design.md`](../sync_server/architectural_design.md) · [`satellite_ble_scanners.md`](./satellite_ble_scanners.md) · [`docs/ble_satellite/architectural_design.md`](../docs/ble_satellite/architectural_design.md)

---

## Problem Statement

Setting up the Android companion app (`android_app`) currently requires manually typing the home server's LAN IP address and port (`http://<lan-ip>:8765`) during onboarding or whenever the server's LAN IP changes. Because the server is already on the same local Wi-Fi network during setup, clients should be able to discover LocalVitals automatically with a single tap instead of manual IP entry.

---

## Goal

Eliminate manual LAN IP/port configuration for **both `android_app` and `ble_satellite` (Raspberry Pi Zero)** by advertising the LocalVitals home server over **mDNS / DNS-SD (`_localvitals._tcp.local.`)** (with optional UDP LAN discovery fallback). Requiring devices to be on the same home LAN for auto-discovery is an accepted constraint; manual URL entry remains available as a fallback for remote/VPN setups.

---

## Planned Capabilities

### 1. Server-Side mDNS / DNS-SD Advertisement (`sync_server`)
- **Service Type:** `_localvitals._tcp.local.`
- **Host Networking Fit:** `sync_server` already runs with `network_mode: host` (and mounts `/var/run/dbus`) in [`docker-compose.yml`](../docker-compose.yml), so UDP multicast (`224.0.0.251:5353`) reaches the LAN directly without changing `web_dashboard`'s bridged port mapping.
- **Coexistence with Home Assistant on UDP 5353:**
  - UDP port `5353` supports shared multicast binding (`SO_REUSEADDR` / `SO_REUSEPORT`) alongside Home Assistant's `zeroconf` and Linux `avahi-daemon`.
  - Support registering either via host **`avahi-daemon` over D-Bus** (preferred when Avahi is present on the Linux host, avoiding a second mDNS stack) or Python **`zeroconf`** fallback—configurable via env (`MDNS_ENABLED=true`, `MDNS_SERVICE_NAME`, `WATCH_VIZ_PORT`).
- **Advertised TXT Records (Non-Sensitive Only):**
  - `version=1`
  - `api_path=/api/v1`
  - `ingest_port=<sync_server_ingest_port>` *(for `ble_satellite` HTTP delta uploads)*
  - `mqtt_port=<mqtt_port>` *(optional, when MQTT broker is co-located on the home server)*
  - `auth_required=true|false`
  - `server_name=LocalVitals`
  - *(Never broadcast `WATCH_API_TOKEN`, MQTT passwords, user profiles, or private credentials over LAN multicast.)*

### 2. Optional Lightweight UDP LAN Broadcast Fallback
- Provide an optional secondary discovery listener (e.g., UDP `8766`, configurable via `LAN_DISCOVERY_UDP_PORT`) where clients broadcast `"LOCALVITALS_DISCOVER"` on the LAN and `sync_server` replies with `{ "port": 8765, "name": "LocalVitals", "api_path": "/api/v1", "auth_required": true }`.
- Useful on routers/networks where mDNS multicast is filtered or Avahi is disabled.

### 3. Android Client Discovery UX (`android_app`)
- **Native `NsdManager` Integration (Zero New Dependencies):**
  - Use Android's built-in `android.net.nsd.NsdManager` (`discoverServices` + modern `registerServiceInfoCallback` available on `minSdk = 35`) to browse `_localvitals._tcp.` while the Onboarding or Server Settings screen is open.
  - Uses already-declared `INTERNET` and `ACCESS_LOCAL_NETWORK` permissions in [`AndroidManifest.xml`](../android_app/app/src/main/AndroidManifest.xml).
  - Automatically stop discovery when leaving the screen to save battery.
- **1-Tap Picker UI:**
  - Display a **"Local Servers Found"** section above the manual LAN URL field showing each discovered instance (`server_name`, resolved `ip:port`, and whether a Bearer token is required).
  - Tapping a discovered server auto-fills the Local LAN URL and runs the existing `/api/v1/health` / connection verification check immediately.
  - Keep manual LAN URL + optional Remote/VPN URL fields intact for cross-VLAN and away-from-home VPN configurations.

### 4. Satellite Auto-Discovery (`ble_satellite` on Raspberry Pi Zero)
- When `SYNC_API_URL` (or `MQTT_HOST`) is omitted in a Pi Zero's `.env`, `ble_satellite` resolves `_localvitals._tcp.local.` on startup (via `avahi-browse` / lightweight mDNS or the UDP LAN broadcast fallback) to auto-discover the main server's IP, `ingest_port`, and co-located `mqtt_port`.
- If the main server's LAN IP changes, satellites automatically re-discover it on reconnect without needing SSH `.env` edits across `N` Pi Zeros.
- Explicit `.env` values (`SYNC_API_URL`, `MQTT_HOST`) always override auto-discovery when pinned.

### 5. Optional QR Code Pairing (`web_dashboard` + `android_app`)
- Because mDNS cannot safely transmit `WATCH_API_TOKEN` or a Remote/VPN URL, a future **"Pair Mobile App"** QR modal in `web_dashboard` can complement mDNS by encoding `{ lan_url, remote_url, token }` for 1-scan setup using Android's existing CameraX barcode scanner.

---

## Open Design Details (for future PRD)

- **Avahi D-Bus vs. Python `zeroconf`:** Prefer Avahi D-Bus when `/var/run/dbus` exposes `org.freedesktop.Avahi`, automatically falling back to `zeroconf` when Avahi is absent.
- **Multiple Network Interfaces:** Ensure the announcer advertises the host's LAN IPv4 address (excluding loopback `127.0.0.1`, Docker bridge `172.17.x.x`, and VPN-only interfaces unless desired).
- **IP Change Auto-Recovery (Post-MVP):** If a saved LAN URL stops responding on Home Wi-Fi, optionally trigger a quick background mDNS re-resolve before falling back to the Remote/VPN URL.
