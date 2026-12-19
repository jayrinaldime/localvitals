# Epic 22: Server LAN Auto-Discovery (mDNS / DNS-SD &amp; UDP Fallback)

**Status:** `Ongoing` *(Stories 22.1–22.3 implemented &amp; automated gates green; awaiting on-device LAN UAT)*

## Goal
Eliminate manual LAN IP/port typing when connecting the **LocalVitals Android app (`android_app/`)** (and future `ble_satellite` nodes) to the home server by advertising `_localvitals._tcp.local.` over **mDNS / DNS-SD** from `sync_server/` (with an optional lightweight **UDP LAN broadcast fallback**) and adding a 1-tap **"Local Servers Found"** picker to Android Onboarding (`ServerSetupScreen`) and Settings (`ServerConfigSheet`).

> **Roadmap Spec:** [`roadmap/server_lan_auto_discovery.md`](../../roadmap/server_lan_auto_discovery.md)  
> **Scope:** `sync_server/` + `.env.template` + `android_app/` (no DB schema migration, no `web_dashboard/` changes required for MVP).  
> **Out of Scope (Follow-Up):** `ble_satellite` client integration (TXT contract prepared now), QR code pairing (`{lan_url, remote_url, token}`), and background IP-change auto-recovery.

---

## Architecture Overview

```mermaid
flowchart LR
    subgraph Host["Home Server (Linux / Docker host network)"]
        SYNC["sync_server<br/>(network_mode: host)"]
        WEB["web_dashboard<br/>(TCP :8765)"]
        MDNS["mDNS Announcer<br/>(zeroconf, UDP 224.0.0.251:5353)"]
        UDP["UDP Fallback Responder<br/>(optional, UDP :8766)"]
        SYNC --> MDNS
        SYNC --> UDP
    end

    subgraph Phone["Android App (minSdk 35 / targetSdk 37)"]
        NSD["NsdManager<br/>_localvitals._tcp."]
        UCLIENT["UDP Discovery Client<br/>(255.255.255.255:8766)"]
        UI["ServerSetupScreen /<br/>ServerConfigSheet"]
        RESOLVER["ServerEndpointResolver<br/>GET /api/v1/version"]
        NSD --> UI
        UCLIENT --> UI
        UI -->|"1-tap fill & verify"| RESOLVER
    end

    MDNS -. "mDNS multicast<br/>TXT records (no secrets)" .-> NSD
    UDP -. "JSON reply<br/>LOCALVITALS_DISCOVER" .-> UCLIENT
    RESOLVER -->|"HTTP probe"| WEB
```

### Why `sync_server/` Hosts the Announcer (Not `web_dashboard/`)
- In [`docker-compose.yml`](../../docker-compose.yml), `sync-server` already runs with `network_mode: host`, so UDP multicast (`224.0.0.251:5353`) and UDP broadcasts (`255.255.255.255:8766`) reach the LAN directly.
- `web-dashboard` uses bridged port mapping (`8765:8765`), which blocks link-local multicast across the Docker bridge.
- `sync-server` reads `WATCH_VIZ_PORT` (default `8765`) and checks whether `WATCH_API_TOKEN` is non-empty to set `auth_required=true|false` without ever broadcasting the token.

---

## Wire Contracts

### 1. mDNS / DNS-SD Service Advertisement
- **Service Type:** `_localvitals._tcp.local.`
- **Instance Name:** `<MDNS_SERVICE_NAME>._localvitals._tcp.local.` (default `LocalVitals`)
- **Port:** `WATCH_VIZ_PORT` (default `8765`)
- **Addresses:** Non-loopback, non-link-local, non-Docker-bridge (`172.16.0.0/12`), and non-CGNAT/VPN (`100.64.0.0/10`, e.g., Tailscale) LAN IPv4 addresses unless overridden via `MDNS_BIND_IPS`.
- **Coexistence:** `zeroconf` uses `SO_REUSEADDR` / `SO_REUSEPORT` on UDP `5353` so it coexists cleanly with other host-networked Docker containers (e.g., Home Assistant, Music Assistant) and works even when `avahi-daemon` is inactive/absent — no extra `apt` packages or D-Bus Avahi config changes required.
- **Graceful Degradation:** If mDNS or UDP fails to bind (e.g., restricted container/network), log a warning and keep BLE sync & MQTT running normally.

**TXT Records (Non-Sensitive Only):**

| Key | Example | Description |
| --- | --- | --- |
| `version` | `1` | Discovery contract version |
| `api_path` | `/api/v1` | REST API base path |
| `server_name` | `LocalVitals` | Human-readable display name |
| `auth_required` | `true` / `false` | Whether `WATCH_API_TOKEN` is set (never the token itself) |
| `mqtt_port` | `1883` | Optional; included only when `MQTT_HOST` is local/advertised |
| `ingest_port` | `8766` | Optional; reserved for future `ble_satellite` HTTP ingest |

> [!CAUTION]
> Never broadcast `WATCH_API_TOKEN`, MQTT credentials, user profile names, slugs, or health data in mDNS TXT records or UDP discovery replies.

### 2. Optional UDP LAN Broadcast Fallback
- **Port:** `LAN_DISCOVERY_UDP_PORT` (default `8766`; set `0` to disable).
- **Request:** ASCII payload `LOCALVITALS_DISCOVER` sent to `255.255.255.255:<port>` (and/or subnet broadcast).
- **Response (unicast JSON to sender):**
  ```json
  {
    "version": 1,
    "name": "LocalVitals",
    "port": 8765,
    "api_path": "/api/v1",
    "auth_required": false
  }
  ```

---

## Configuration (`.env.template` &amp; `SyncServerSettings`)

| Variable | Default | Description |
| --- | --- | --- |
| `MDNS_ENABLED` | `true` | Enable `_localvitals._tcp.local.` mDNS advertisement |
| `MDNS_SERVICE_NAME` | `LocalVitals` | Friendly instance name shown on phones |
| `MDNS_BIND_IPS` | *(auto)* | Optional comma-separated IPv4 list overriding interface auto-detection |
| `LAN_DISCOVERY_UDP_PORT` | `8766` | Optional UDP broadcast fallback port (`0` disables) |
| `WATCH_VIZ_PORT` | `8765` | Already exists in `.env.template`; advertised as service port |
| `WATCH_API_TOKEN` | *(empty)* | Already exists in `.env.template`; read **only** as boolean `auth_required` |

---

## Story Dependency Flow

```mermaid
flowchart LR
    S1["Story 22.1<br/>sync_server mDNS &amp;<br/>UDP Fallback Announcer"] --> S3["Story 22.3<br/>Android Onboarding &amp;<br/>Settings Picker UI"]
    S2["Story 22.2<br/>Android NsdManager &amp;<br/>UDP Discovery Client"] --> S3
```

## Stories

| Story | Scope | Title | Status |
| --- | --- | --- | --- |
| [Story 22.1](./story-22.1-sync-server-mdns-and-udp-announcer.md) | `sync_server/`, `.env.template` | Server-Side mDNS (`zeroconf`) &amp; Optional UDP LAN Discovery Announcer | `[x]` Completed |
| [Story 22.2](./story-22.2-android-nsd-discovery-and-udp-fallback.md) | `android_app/` | Android `NsdManager` (`registerServiceInfoCallback`) &amp; UDP Fallback Client | `[x]` Completed |
| [Story 22.3](./story-22.3-android-onboarding-and-settings-picker-ui.md) | `android_app/` | 1-Tap **"Local Servers Found"** Picker in Onboarding &amp; Server Settings | `[x]` Completed |

---

## Automated Verification Gate
- **Python (`sync_server/`):** `uv run pytest sync_server/`, `uv run ruff check sync_server/`, `uv run black --check sync_server/`, `uv run mypy sync_server/`.
- **Android (`android_app/`):** `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug`.

## User Acceptance Criteria (On-Device &amp; LAN)
- [ ] `sync_server` container logs confirm `_localvitals._tcp.local.` registration with LAN IPv4 (no `127.0.0.1` or `172.17.x.x`) and port `8765`, without interfering with Home Assistant or BlueZ BLE syncs.
- [ ] On the same Wi-Fi LAN, opening **Onboarding → Connect Server** or **Settings → Server Configuration** displays the server under **Local Servers Found** within ~2–3 seconds (after granting `ACCESS_LOCAL_NETWORK` on Android 17+).
- [ ] Tapping the discovered server auto-fills `http://<lan-ip>:8765` and triggers connection verification automatically; if `auth_required=true`, the UI highlights the Bearer Token field clearly.
- [ ] Leaving the setup/settings screen stops discovery cleanly (verified via logcat / no lingering sockets).
- [ ] Manual **Local LAN URL** and **Remote / VPN URL** entry continue to work when mDNS is unavailable or when away from home.
