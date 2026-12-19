"""Unit tests for sync_server LAN auto-discovery (mDNS & UDP fallback)."""

from __future__ import annotations

import asyncio
import json
import socket
from pathlib import Path
from unittest.mock import AsyncMock, patch

import pytest

from core.db.connection import build_engine
from core.db.repository import WatchRepository
from sync_server.config import SyncServerSettings
from sync_server.daemon import WatchSyncDaemon
from sync_server.discovery import (
    UDP_DISCOVER_MAGIC,
    LanDiscoveryService,
    _UdpDiscoveryProtocol,
    build_mdns_properties,
    build_udp_response_payload,
    detect_lan_ipv4_addresses,
    is_lan_ipv4_candidate,
)


def test_is_lan_ipv4_candidate_filters_non_lan_ranges() -> None:
    assert is_lan_ipv4_candidate("192.168.1.50") is True
    assert is_lan_ipv4_candidate("10.0.0.12") is True
    assert is_lan_ipv4_candidate("127.0.0.1") is False
    assert is_lan_ipv4_candidate("169.254.10.5") is False
    assert is_lan_ipv4_candidate("0.0.0.0") is False  # noqa: S104
    assert is_lan_ipv4_candidate("172.17.0.1") is False
    assert is_lan_ipv4_candidate("172.24.0.1") is False
    assert is_lan_ipv4_candidate("100.64.0.42") is False
    assert is_lan_ipv4_candidate("224.0.0.251") is False
    assert is_lan_ipv4_candidate("not-an-ip") is False


def test_detect_lan_ipv4_addresses_filters_and_deduplicates() -> None:
    candidates = [
        "127.0.0.1",
        "192.168.1.50",
        "172.17.0.1",
        "100.64.0.5",
        "169.254.1.2",
        "192.168.1.51",
        "192.168.1.50",
    ]
    assert detect_lan_ipv4_addresses(candidates=candidates) == [
        "192.168.1.50",
        "192.168.1.51",
    ]


def test_detect_lan_ipv4_addresses_respects_override_ips() -> None:
    result = detect_lan_ipv4_addresses(
        override_ips=["192.168.1.50", "invalid", "192.168.1.50", "10.0.0.5"]
    )
    assert result == ["192.168.1.50", "10.0.0.5"]


def test_mdns_properties_and_udp_payload_exclude_secrets(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("WATCH_API_TOKEN", "super-secret-token-value")
    monkeypatch.setenv("MDNS_SERVICE_NAME", "HomeVitals")
    monkeypatch.setenv("WATCH_VIZ_PORT", "8765")
    monkeypatch.setenv("MQTT_HOST", "127.0.0.1")
    monkeypatch.setenv("MQTT_PORT", "1883")

    settings = SyncServerSettings.from_env()
    props = build_mdns_properties(settings)
    assert props == {
        "version": "1",
        "api_path": "/api/v1",
        "server_name": "HomeVitals",
        "auth_required": "true",
        "mqtt_port": "1883",
    }
    assert "super-secret-token-value" not in json.dumps(props)

    udp_bytes = build_udp_response_payload(settings)
    udp_data = json.loads(udp_bytes.decode("utf-8"))
    assert udp_data == {
        "version": 1,
        "name": "HomeVitals",
        "port": 8765,
        "api_path": "/api/v1",
        "auth_required": True,
        "mqtt_port": 1883,
    }
    assert b"super-secret-token-value" not in udp_bytes


def test_mdns_properties_omit_mqtt_port_for_remote_broker() -> None:
    settings = SyncServerSettings(mqtt_host="192.168.1.99", auth_required=False)
    props = build_mdns_properties(settings)
    assert "mqtt_port" not in props
    assert props["auth_required"] == "false"


def test_udp_protocol_replies_only_to_valid_magic() -> None:
    sent: list[tuple[bytes, tuple[str, int]]] = []

    class DummyTransport(asyncio.DatagramTransport):
        def sendto(self, data: bytes, addr: tuple[str, int] | None = None) -> None:  # type: ignore[override]
            assert addr is not None
            sent.append((data, addr))

    response = b'{"version":1,"name":"LocalVitals","port":8765}'
    proto = _UdpDiscoveryProtocol(response)
    proto.connection_made(DummyTransport())

    proto.datagram_received(b"NOPE", ("192.168.1.20", 12345))
    assert sent == []

    proto.datagram_received(UDP_DISCOVER_MAGIC, ("192.168.1.20", 12345))
    proto.datagram_received(b" localvitals_discover \n", ("192.168.1.21", 54321))
    assert sent == [
        (response, ("192.168.1.20", 12345)),
        (response, ("192.168.1.21", 54321)),
    ]


def test_udp_responder_roundtrip_on_ephemeral_port() -> None:
    # Find a free UDP port
    with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]

    async def _run() -> None:
        settings = SyncServerSettings(
            mdns_enabled=False,
            lan_discovery_udp_port=port,
            web_dashboard_port=8765,
            mdns_service_name="LocalVitals",
        )
        service = LanDiscoveryService(settings)
        await service.start()
        try:
            loop = asyncio.get_running_loop()

            def _probe() -> dict[str, object]:
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as client:
                    client.settimeout(2.0)
                    client.sendto(UDP_DISCOVER_MAGIC, ("127.0.0.1", port))
                    raw, _ = client.recvfrom(1024)
                    return json.loads(raw.decode("utf-8"))  # type: ignore[no-any-return]

            data = await loop.run_in_executor(None, _probe)
            assert data["name"] == "LocalVitals"
            assert data["port"] == 8765
            assert data["api_path"] == "/api/v1"
        finally:
            await service.stop()

    asyncio.run(_run())


def test_discovery_service_degrades_gracefully_on_bind_error() -> None:
    async def _run() -> None:
        settings = SyncServerSettings(
            mdns_enabled=True,
            mdns_bind_ips=["192.168.1.50"],
            lan_discovery_udp_port=8766,
        )
        service = LanDiscoveryService(settings)
        loop = asyncio.get_running_loop()
        with (
            patch(
                "sync_server.discovery.AsyncZeroconf",
                side_effect=OSError("multicast unavailable"),
            ),
            patch.object(
                loop,
                "create_datagram_endpoint",
                new=AsyncMock(side_effect=OSError("port in use")),
            ),
        ):
            await service.start()
            await service.stop()

    asyncio.run(_run())


def test_daemon_starts_and_stops_discovery(tmp_path: Path) -> None:
    class FakeDiscovery:
        def __init__(self) -> None:
            self.started = False
            self.stopped = False

        async def start(self) -> None:
            self.started = True

        async def stop(self) -> None:
            self.stopped = True

    class DummyMqtt:
        def start(self, loop: asyncio.AbstractEventLoop, on_command: object) -> None:
            return None

        def stop(self) -> None:
            return None

        def publish_snapshot(self, *args: object, **kwargs: object) -> None:
            return None

    async def _run() -> None:
        settings = SyncServerSettings(db_path=tmp_path / "test.db", heartbeat_path=tmp_path / "hb")
        repo = WatchRepository(build_engine(db_path=settings.db_path))
        discovery = FakeDiscovery()
        daemon = WatchSyncDaemon(
            settings=settings,
            repo=repo,
            mqtt_bridge=DummyMqtt(),  # type: ignore[arg-type]
            discovery=discovery,
        )
        daemon.request_stop()
        await daemon.run()
        assert discovery.started is True
        assert discovery.stopped is True

    asyncio.run(_run())
