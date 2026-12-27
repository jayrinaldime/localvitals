"""Tests for Story 24.3: multi-watch driver routing, per-device cadence & fault isolation."""

from __future__ import annotations

import asyncio
import time
from pathlib import Path
from typing import Any, Literal

from core.ble.discovery import PresenceResult
from core.ble.wearables import DRIVER_ID_QCWIRELESS_HK13
from core.ble.zepp.constants import DRIVER_ID_ZEPP_HELIO_STRAP
from core.db.connection import build_engine
from core.db.repository import WatchRepository
from core.sync.engine import SyncResult
from sync_server.ble_ops import CommandAck
from sync_server.config import SyncServerSettings
from sync_server.daemon import WatchSyncDaemon

HK13_MAC = "AA:BB:CC:DD:EE:10"
HELIO_MAC = "AA:BB:CC:DD:EE:20"


class _FakeMultiWatchBLE:
    def __init__(self, *, fail_macs: set[str] | None = None) -> None:
        self.fail_macs = set(fail_macs or set())
        self.scan_calls: list[tuple[str | None, str | None]] = []
        self.sync_calls: list[tuple[str | None, str | None]] = []
        self.find_calls: list[tuple[str | None, str | None]] = []
        self.vibrate_calls: list[tuple[str | None, str | None]] = []
        self._run_seq = 0

    async def scan_presence(
        self,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        driver_id: str | None = None,
    ) -> PresenceResult:
        _ = device_name
        self.scan_calls.append((device_mac, driver_id))
        if device_mac in self.fail_macs:
            raise RuntimeError(f"scan timeout for {device_mac}")
        return PresenceResult(
            detected=True,
            rssi=-60,
            address=device_mac,
            checked_at_utc=int(time.time()),
        )

    async def sync_watch(
        self,
        repo: WatchRepository,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
        user_id: int | None = None,
        assignment_id: int | None = None,
        driver_id: str | None = None,
    ) -> SyncResult:
        _ = (repo, device_name, os_address, user_id, assignment_id)
        self.sync_calls.append((device_mac, driver_id))
        if device_mac in self.fail_macs:
            raise RuntimeError(f"BLE auth/connect failure for {device_mac}")
        self._run_seq += 1
        return SyncResult(
            run_id=self._run_seq,
            device_mac=device_mac or "",
            status="completed",
        )

    async def find_device(
        self,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
        driver_id: str | None = None,
    ) -> CommandAck:
        _ = (device_name, os_address)
        self.find_calls.append((device_mac, driver_id))
        return CommandAck(
            command="find_device",
            status="ok",
            mode="find",
            timestamp_utc=int(time.time()),
            detail=f"ok ({driver_id})",
        )

    async def vibrate(
        self,
        message: str | None = None,
        mode: Literal["notify", "find"] | None = None,
        *,
        device_mac: str | None = None,
        device_name: str | None = None,
        os_address: str | None = None,
        driver_id: str | None = None,
    ) -> CommandAck:
        _ = (message, mode, device_name, os_address)
        self.vibrate_calls.append((device_mac, driver_id))
        return CommandAck(
            command="vibrate",
            status="ok",
            mode="motor_vibrate",
            timestamp_utc=int(time.time()),
            detail=f"ok ({driver_id})",
        )


class _StubMQTT:
    def __init__(self) -> None:
        self.acks: list[Any] = []

    def start(self, loop: Any, command_handler: Any) -> None:
        _ = (loop, command_handler)

    def stop(self) -> None:
        pass

    def publish_presence(self, presence: Any, *, profile_slug: str | None = None) -> None:
        _ = (presence, profile_slug)

    def publish_snapshot(self, snapshot: Any, *, profile_slug: str | None = None) -> None:
        _ = (snapshot, profile_slug)

    def publish_command_ack(self, ack: Any, *, profile_slug: str | None = None) -> None:
        _ = profile_slug
        self.acks.append(ack)


class _StubDiscovery:
    async def start(self) -> None:
        pass

    async def stop(self) -> None:
        pass


def _setup_two_watch_repo(tmp_path: Path) -> WatchRepository:
    engine = build_engine(db_path=tmp_path / "multi_watch.db")
    repo = WatchRepository(engine)
    user = repo.create_user(display_name="Primary", slug="primary", is_default=True)
    repo.set_device_driver_and_interval(
        HK13_MAC,
        driver_id=DRIVER_ID_QCWIRELESS_HK13,
        sync_interval_minutes=30,
        name="HK13_XXXX",
    )
    repo.assign_device(HK13_MAC, user.user_id)

    repo.set_device_driver_and_interval(
        HELIO_MAC,
        driver_id=DRIVER_ID_ZEPP_HELIO_STRAP,
        sync_interval_minutes=15,
        name="Amazfit Helio Strap",
    )
    repo.assign_device(HELIO_MAC, user.user_id)
    return repo


def test_per_device_sync_cadence_15m_helio_vs_30m_hk13(tmp_path: Path) -> None:
    repo = _setup_two_watch_repo(tmp_path)
    ble = _FakeMultiWatchBLE()
    settings = SyncServerSettings(
        db_path=tmp_path / "multi_watch.db",
        ble_secrets_dir=tmp_path / "secrets",
        heartbeat_path=tmp_path / "hb",
        sync_interval_sec=1800,
    )
    daemon = WatchSyncDaemon(
        settings,
        repo=repo,
        ble_ops=ble,
        mqtt_bridge=_StubMQTT(),
        discovery=_StubDiscovery(),
    )

    asyncio.run(daemon.run_presence_check())
    assert set(ble.scan_calls) == {
        (HK13_MAC, DRIVER_ID_QCWIRELESS_HK13),
        (HELIO_MAC, DRIVER_ID_ZEPP_HELIO_STRAP),
    }

    t0 = 1_768_500_000.0
    # Cycle 1 at t0: both watches are due
    asyncio.run(daemon.run_sync_cycle(force=False, now_utc=t0))
    assert ble.sync_calls == [
        (HK13_MAC, DRIVER_ID_QCWIRELESS_HK13),
        (HELIO_MAC, DRIVER_ID_ZEPP_HELIO_STRAP),
    ]
    # Next wait should be ~900s (15 min for Helio Strap, not 1800s!)
    assert 899.0 <= daemon._next_sync_wait_sec(t0) <= 901.0

    # Cycle 2 at t0 + 16 min: ONLY Helio Strap is due; HK13 (30 min) is skipped
    ble.sync_calls.clear()
    asyncio.run(daemon.run_sync_cycle(force=False, now_utc=t0 + 16 * 60))
    assert ble.sync_calls == [(HELIO_MAC, DRIVER_ID_ZEPP_HELIO_STRAP)]

    # Cycle 3 at t0 + 31 min: BOTH are due again (HK13 at 31m >= 30m; Helio at 15m >= 15m)
    ble.sync_calls.clear()
    asyncio.run(daemon.run_sync_cycle(force=False, now_utc=t0 + 31 * 60))
    assert ble.sync_calls == [
        (HK13_MAC, DRIVER_ID_QCWIRELESS_HK13),
        (HELIO_MAC, DRIVER_ID_ZEPP_HELIO_STRAP),
    ]


def test_fault_isolation_when_one_watch_driver_raises(tmp_path: Path) -> None:
    repo = _setup_two_watch_repo(tmp_path)
    ble = _FakeMultiWatchBLE(fail_macs={HELIO_MAC})
    settings = SyncServerSettings(
        db_path=tmp_path / "multi_watch.db",
        ble_secrets_dir=tmp_path / "secrets",
        heartbeat_path=tmp_path / "hb",
    )
    daemon = WatchSyncDaemon(
        settings,
        repo=repo,
        ble_ops=ble,
        mqtt_bridge=_StubMQTT(),
        discovery=_StubDiscovery(),
    )

    # Presence scan failure on Helio must NOT abort HK13 presence scan
    asyncio.run(daemon.run_presence_check())
    assert (HK13_MAC, DRIVER_ID_QCWIRELESS_HK13) in ble.scan_calls
    assert (HELIO_MAC, DRIVER_ID_ZEPP_HELIO_STRAP) in ble.scan_calls

    # Sync failure on Helio must NOT block HK13 sync
    synced = asyncio.run(daemon.run_sync_cycle(force=True, now_utc=1_768_500_000.0))
    assert synced is True
    assert (HK13_MAC, DRIVER_ID_QCWIRELESS_HK13) in ble.sync_calls
    assert (HELIO_MAC, DRIVER_ID_ZEPP_HELIO_STRAP) in ble.sync_calls
    assert daemon._sync_missed.get(HK13_MAC) is False
    assert daemon._sync_missed.get(HELIO_MAC) is True
