"""LAN auto-discovery via mDNS / DNS-SD (zeroconf) and optional UDP broadcast fallback."""

from __future__ import annotations

import asyncio
import ipaddress
import json
import logging
import re
import socket
from collections.abc import Iterable, Sequence
from typing import Any, Protocol

import ifaddr
from zeroconf import ServiceInfo
from zeroconf.asyncio import AsyncZeroconf

from sync_server.config import SyncServerSettings

LOGGER = logging.getLogger(__name__)

MDNS_SERVICE_TYPE = "_localvitals._tcp.local."
DISCOVERY_VERSION = 1
DISCOVERY_API_PATH = "/api/v1"
UDP_DISCOVER_MAGIC = b"LOCALVITALS_DISCOVER"

_DOCKER_BRIDGE_NET = ipaddress.IPv4Network("172.16.0.0/12")
_CGNAT_VPN_NET = ipaddress.IPv4Network("100.64.0.0/10")
_SAFE_NAME_RE = re.compile(r"[^A-Za-z0-9 _-]+")


class LanDiscoveryProtocol(Protocol):
    async def start(self) -> None: ...

    async def stop(self) -> None: ...


def is_lan_ipv4_candidate(addr: str) -> bool:
    """Return True if *addr* is a routable LAN IPv4 address (not loopback/Docker/CGNAT)."""
    try:
        ip = ipaddress.IPv4Address(addr.strip())
    except ipaddress.AddressValueError:
        return False

    if ip.is_loopback or ip.is_link_local or ip.is_unspecified or ip.is_multicast:
        return False
    return not (ip in _DOCKER_BRIDGE_NET or ip in _CGNAT_VPN_NET)


def _iter_host_ipv4_addresses() -> list[str]:
    ips: list[str] = []
    for adapter in ifaddr.get_adapters():
        for adapter_ip in adapter.ips:
            if isinstance(adapter_ip.ip, str):
                ips.append(adapter_ip.ip)
    return ips


def detect_lan_ipv4_addresses(
    override_ips: Sequence[str] | None = None,
    candidates: Iterable[str] | None = None,
) -> list[str]:
    """Return deduplicated LAN IPv4 addresses for mDNS advertisement."""
    if override_ips:
        selected: list[str] = []
        for raw in override_ips:
            try:
                ip = str(ipaddress.IPv4Address(raw.strip()))
            except ipaddress.AddressValueError:
                LOGGER.warning("Ignoring invalid MDNS_BIND_IPS entry: %r", raw)
                continue
            if ip not in selected:
                selected.append(ip)
        return selected

    source = candidates if candidates is not None else _iter_host_ipv4_addresses()
    result: list[str] = []
    for raw in source:
        cleaned = raw.strip()
        if is_lan_ipv4_candidate(cleaned) and cleaned not in result:
            result.append(cleaned)
    return result


def _sanitize_service_instance_name(name: str) -> str:
    cleaned = _SAFE_NAME_RE.sub("", name).strip()
    return cleaned or "LocalVitals"


def _is_local_mqtt_host(host: str) -> bool:
    normalized = host.strip().lower()
    return normalized in {"127.0.0.1", "localhost", "::1", "0.0.0.0"}  # noqa: S104


def build_mdns_properties(settings: SyncServerSettings) -> dict[str, str]:
    """Build strictly non-sensitive mDNS TXT properties."""
    props: dict[str, str] = {
        "version": str(DISCOVERY_VERSION),
        "api_path": DISCOVERY_API_PATH,
        "server_name": settings.mdns_service_name.strip() or "LocalVitals",
        "auth_required": "true" if settings.auth_required else "false",
    }
    if _is_local_mqtt_host(settings.mqtt_host):
        props["mqtt_port"] = str(settings.mqtt_port)
    return props


def build_udp_response_payload(settings: SyncServerSettings) -> bytes:
    """Build compact non-sensitive JSON payload for UDP discovery replies."""
    payload: dict[str, Any] = {
        "version": DISCOVERY_VERSION,
        "name": settings.mdns_service_name.strip() or "LocalVitals",
        "port": settings.web_dashboard_port,
        "api_path": DISCOVERY_API_PATH,
        "auth_required": settings.auth_required,
    }
    if _is_local_mqtt_host(settings.mqtt_host):
        payload["mqtt_port"] = settings.mqtt_port
    return json.dumps(payload, separators=(",", ":")).encode("utf-8")


class _UdpDiscoveryProtocol(asyncio.DatagramProtocol):
    def __init__(self, response_bytes: bytes) -> None:
        self._response_bytes = response_bytes
        self._transport: asyncio.DatagramTransport | None = None

    def connection_made(self, transport: asyncio.BaseTransport) -> None:
        if isinstance(transport, asyncio.DatagramTransport):
            self._transport = transport

    def datagram_received(self, data: bytes, addr: tuple[str | Any, int]) -> None:
        if self._transport is None:
            return
        if data.strip().upper() != UDP_DISCOVER_MAGIC:
            return
        try:
            self._transport.sendto(self._response_bytes, addr)
        except OSError:
            LOGGER.debug("Failed sending UDP discovery reply to %s", addr, exc_info=True)


class LanDiscoveryService:
    """Manages mDNS advertisement and optional UDP LAN broadcast fallback."""

    def __init__(self, settings: SyncServerSettings) -> None:
        self._settings = settings
        self._aiozc: AsyncZeroconf | None = None
        self._service_info: ServiceInfo | None = None
        self._udp_transport: asyncio.DatagramTransport | None = None

    async def start(self) -> None:
        if self._settings.mdns_enabled:
            await self._start_mdns()
        if self._settings.lan_discovery_udp_port > 0:
            await self._start_udp()

    async def _start_mdns(self) -> None:
        ips = detect_lan_ipv4_addresses(self._settings.mdns_bind_ips)
        if not ips:
            LOGGER.warning("mDNS discovery skipped: no suitable LAN IPv4 addresses detected.")
            return

        instance = _sanitize_service_instance_name(self._settings.mdns_service_name)
        service_name = f"{instance}.{MDNS_SERVICE_TYPE}"
        properties = build_mdns_properties(self._settings)
        addresses = [socket.inet_aton(ip) for ip in ips]
        info = ServiceInfo(
            type_=MDNS_SERVICE_TYPE,
            name=service_name,
            addresses=addresses,
            port=self._settings.web_dashboard_port,
            properties=properties,
        )

        try:
            aiozc = AsyncZeroconf(interfaces=ips)
            await aiozc.async_register_service(info, allow_name_change=True)
            self._aiozc = aiozc
            self._service_info = info
            LOGGER.info(
                "mDNS registered %s on %s:%d (auth_required=%s)",
                info.name,
                ", ".join(ips),
                self._settings.web_dashboard_port,
                properties["auth_required"],
            )
        except Exception:
            LOGGER.warning(
                "Failed to start mDNS announcer; continuing without mDNS.",
                exc_info=True,
            )
            await self._stop_mdns()

    async def _start_udp(self) -> None:
        loop = asyncio.get_running_loop()
        response_bytes = build_udp_response_payload(self._settings)
        port = self._settings.lan_discovery_udp_port
        try:
            transport, _ = await loop.create_datagram_endpoint(
                lambda: _UdpDiscoveryProtocol(response_bytes),
                local_addr=("0.0.0.0", port),  # noqa: S104
                allow_broadcast=True,
                reuse_port=hasattr(socket, "SO_REUSEPORT"),
            )
            self._udp_transport = transport
            LOGGER.info("UDP LAN discovery responder listening on 0.0.0.0:%d", port)
        except OSError:
            LOGGER.warning(
                "Failed to bind UDP LAN discovery port %d; continuing without UDP fallback.",
                port,
                exc_info=True,
            )

    async def stop(self) -> None:
        await self._stop_udp()
        await self._stop_mdns()

    async def _stop_udp(self) -> None:
        if self._udp_transport is not None:
            self._udp_transport.close()
            self._udp_transport = None

    async def _stop_mdns(self) -> None:
        aiozc = self._aiozc
        info = self._service_info
        self._aiozc = None
        self._service_info = None
        if aiozc is None:
            return
        try:
            if info is not None:
                await aiozc.async_unregister_service(info)
            await aiozc.async_close()
        except Exception:
            LOGGER.debug("Error while shutting down mDNS announcer", exc_info=True)
