# Story 22.1: Server-Side mDNS (`zeroconf`) &amp; Optional UDP LAN Discovery Announcer

**Status:** `[x]` Completed  
**Scope:** `sync_server/`, `.env.template`

## Goal
Advertise the LocalVitals home server over **mDNS / DNS-SD (`_localvitals._tcp.local.`)** and an optional lightweight **UDP broadcast fallback (`8766`)** from `sync_server/` (which already runs with `network_mode: host`), exposing only non-sensitive metadata and degrading gracefully if socket binding fails.

## Implementation Tasks
1. **Dependency (`sync_server/pyproject.toml` + `uv.lock`):**
   - Add pinned pure-Python `zeroconf` dependency to `sync_server/pyproject.toml` (no new OS packages required in `sync_server/Dockerfile`).
2. **Configuration (`sync_server/src/sync_server/config.py` &amp; `.env.template`):**
   - Add to `SyncServerSettings`:
     - `mdns_enabled: bool = True` (`MDNS_ENABLED`)
     - `mdns_service_name: str = "LocalVitals"` (`MDNS_SERVICE_NAME`)
     - `mdns_bind_ips: list[str] = []` (`MDNS_BIND_IPS`, comma-separated override)
     - `lan_discovery_udp_port: int = 8766` (`LAN_DISCOVERY_UDP_PORT`, `0` disables)
     - `web_dashboard_port: int = 8765` (`WATCH_VIZ_PORT`)
     - `auth_required: bool = False` (derived from `bool(_env_str("WATCH_API_TOKEN"))` — never store/log the token itself)
   - Document these variables in `.env.template`.
3. **Discovery Module (`sync_server/src/sync_server/discovery.py`):**
   - Implement LAN IPv4 selection helper (`detect_lan_ipv4_addresses(override_ips)`):
     - If `override_ips` is non-empty, validate and return those IPv4 addresses.
     - Otherwise enumerate host IPv4 addresses and exclude loopback (`127.0.0.0/8`), link-local (`169.254.0.0/16`), unspecified (`0.0.0.0`), Docker bridge subnets (`172.16.0.0/12`), and CGNAT/VPN subnets (`100.64.0.0/10`, e.g., Tailscale).
   - Implement `build_mdns_properties(settings)` returning non-sensitive TXT bytes: `version=1`, `api_path=/api/v1`, `server_name`, `auth_required` (`"true"`/`"false"`), and optional `mqtt_port` (only when `mqtt_host` is local/advertisable).
   - Implement `MdnsAnnouncer` wrapping `zeroconf.asyncio.AsyncZeroconf` + `ServiceInfo("_localvitals._tcp.local.", f"{safe_name}._localvitals._tcp.local.", ...)` with clean `start()` / `stop()` lifecycle.
   - Implement `UdpDiscoveryResponder` (`asyncio.DatagramProtocol`) listening on `0.0.0.0:<LAN_DISCOVERY_UDP_PORT>` when `> 0`, replying to `b"LOCALVITALS_DISCOVER"` (case-insensitive, stripped) with compact JSON `{version, name, port, api_path, auth_required}` and ignoring malformed packets.
   - Wrap both in `LanDiscoveryService` (injectable protocol for daemon unit tests) that catches/logs `OSError` / bind failures without crashing `WatchSyncDaemon`.
4. **Daemon Lifecycle (`sync_server/src/sync_server/daemon.py`):**
   - Accept optional `discovery: LanDiscoveryProtocol | None = None` in `WatchSyncDaemon.__init__`.
   - Call `await self._discovery.start()` inside `WatchSyncDaemon.run()` and `await self._discovery.stop()` inside the `finally` block.

## Automated Unit Test Criteria
- `detect_lan_ipv4_addresses` filters out `127.0.0.1`, `169.254.x.x`, `172.17.x.x`, and `100.64.0.0/10` (CGNAT/VPN), and respects `MDNS_BIND_IPS` overrides.
- `build_mdns_properties` includes exact keys (`version`, `api_path`, `server_name`, `auth_required`) and never leaks `WATCH_API_TOKEN`.
- `UdpDiscoveryResponder` responds with valid JSON to `LOCALVITALS_DISCOVER` and silently ignores invalid datagrams.
- `LanDiscoveryService` degrades gracefully when `start()` raises `OSError`.
- `WatchSyncDaemon.run()` calls `discovery.start()` on startup and `discovery.stop()` on shutdown.
- Verification commands: `uv run pytest sync_server/`, `uv run ruff check sync_server/`, `uv run black --check sync_server/`, `uv run mypy sync_server/`.

## Evidence &amp; Artifacts
- *(To be populated during implementation in `epics/epic-22-server-lan-auto-discovery/artifacts/`.)*
