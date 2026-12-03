"""Unit tests for WatchSyncDaemon scheduling, MQTT commands, and SQLite backups."""

from __future__ import annotations

import asyncio
from pathlib import Path
from typing import Literal

from core.analytics.state_evaluator import WatchStateSnapshot
from core.db.connection import build_engine
from core.db.repository import WatchRepository
from core.sync.engine import SyncResult
from sync_server.ble_ops import CommandAck, PresenceResult
from sync_server.config import SyncServerSettings
from sync_server.daemon import WatchSyncDaemon, backup_sqlite_db
from sync_server.mqtt_bridge import CommandCallback

MAC = "AA:BB:CC:DD:EE:FF"


class FakeBLEOps:
    def __init__(self, detected: bool = True) -> None:
        self.detected = detected
        self.sync_calls = 0
        self.find_calls = 0
        self.vibrate_calls: list[tuple[str | None, str | None]] = []

    async def scan_presence(self) -> PresenceResult:
        return PresenceResult(
            detected=self.detected,
            rssi=-52 if self.detected else None,
            address=MAC if self.detected else None,
            checked_at_utc=1_700_000_100,
        )

    async def sync_watch(self, repo: WatchRepository) -> SyncResult:
        self.sync_calls += 1
        return SyncResult(run_id=self.sync_calls, device_mac=MAC, status="completed")

    async def find_device(self) -> CommandAck:
        self.find_calls += 1
        return CommandAck(
            command="find_device",
            status="ok",
            mode="find",
            timestamp_utc=1_700_000_200,
            detail="ok",
        )

    async def vibrate(
        self, message: str | None = None, mode: Literal["notify", "find"] | None = None
    ) -> CommandAck:
        self.vibrate_calls.append((message, mode))
        return CommandAck(
            command="vibrate",
            status="ok",
            mode=mode or "notify",
            timestamp_utc=1_700_000_300,
            detail="ok",
        )


class FakeMQTTBridge:
    def __init__(self) -> None:
        self.presences: list[PresenceResult] = []
        self.snapshots: list[WatchStateSnapshot] = []
        self.acks: list[CommandAck] = []
        self.started = False
        self.stopped = False

    def start(self, loop: asyncio.AbstractEventLoop, on_command: CommandCallback) -> None:
        self.started = True

    def stop(self) -> None:
        self.stopped = True

    def publish_presence(self, presence: PresenceResult) -> None:
        self.presences.append(presence)

    def publish_snapshot(self, snapshot: WatchStateSnapshot) -> None:
        self.snapshots.append(snapshot)

    def publish_command_ack(self, ack: CommandAck) -> None:
        self.acks.append(ack)


def test_daemon_presence_sync_and_commands(tmp_path: Path) -> None:
    heartbeat = tmp_path / "hb"
    settings = SyncServerSettings(
        watch_mac=MAC,
        db_url="sqlite:///:memory:",
        heartbeat_path=heartbeat,
    )
    repo = WatchRepository(build_engine(db_url="sqlite:///:memory:"))
    ble = FakeBLEOps(detected=False)
    mqtt = FakeMQTTBridge()
    daemon = WatchSyncDaemon(settings=settings, repo=repo, ble_ops=ble, mqtt_bridge=mqtt)

    async def _scenario() -> None:
        # 1. Watch away -> presence publishes OFF, sync cycle is skipped
        p1 = await daemon.run_presence_check()
        assert p1.detected is False
        assert heartbeat.exists()
        ran_away = await daemon.run_sync_cycle()
        assert ran_away is False
        assert ble.sync_calls == 0

        # 2. Watch returns home -> presence publishes ON, sync cycle runs
        ble.detected = True
        p2 = await daemon.run_presence_check()
        assert p2.detected is True
        assert p2.rssi == -52
        ran_home = await daemon.run_sync_cycle()
        assert ran_home is True
        assert ble.sync_calls == 1

        # 3. Home Assistant MQTT commands -> Find Device & Vibrate
        await daemon.handle_mqtt_command("find_device", {})
        await daemon.handle_mqtt_command("vibrate", {"message": "TTS incoming", "mode": "notify"})

    asyncio.run(_scenario())

    assert len(mqtt.presences) == 2
    assert len(mqtt.snapshots) == 2
    assert ble.find_calls == 1
    assert ble.vibrate_calls == [("TTS incoming", "notify")]
    assert [a.command for a in mqtt.acks] == ["find_device", "vibrate"]
    assert all(a.status == "ok" for a in mqtt.acks)


def test_backup_sqlite_db_creates_and_prunes(tmp_path: Path) -> None:
    db_file = tmp_path / "watch_health.db"
    db_url = f"sqlite:///{db_file}"
    build_engine(db_url=db_url)
    backup_dir = tmp_path / "backups"

    # Pre-seed 3 dummy old backups and verify keep_count=2 prunes down to 2
    backup_dir.mkdir(parents=True, exist_ok=True)
    for name in (
        "watch_health_20260101_000001.db",
        "watch_health_20260102_000001.db",
        "watch_health_20260103_000001.db",
    ):
        (backup_dir / name).write_bytes(b"old")

    created = backup_sqlite_db(db_url, backup_dir, keep_count=2)
    assert created is not None
    assert created.exists()
    remaining = sorted(backup_dir.glob("watch_health_*.db"))
    assert len(remaining) == 2


def test_missed_sync_triggers_immediate_retry_on_presence(tmp_path: Path) -> None:
    """When a sync is skipped or fails, the next detected=True presence wakes _sync_loop."""
    settings = SyncServerSettings(
        watch_mac=MAC,
        db_url="sqlite:///:memory:",
        heartbeat_path=tmp_path / "hb",
        sync_interval_sec=1800,
    )
    repo = WatchRepository(build_engine(db_url="sqlite:///:memory:"))
    ble = FakeBLEOps(detected=False)
    mqtt = FakeMQTTBridge()
    daemon = WatchSyncDaemon(settings=settings, repo=repo, ble_ops=ble, mqtt_bridge=mqtt)

    async def _scenario() -> None:
        sync_task = asyncio.create_task(daemon._sync_loop())
        try:
            # 1. First presence check is away -> initial sync cycle skips and marks missed
            await daemon.run_presence_check()
            await asyncio.sleep(0.05)
            assert ble.sync_calls == 0

            # 2. Watch returns -> presence check wakes _sync_loop immediately (not 1800s!)
            ble.detected = True
            await daemon.run_presence_check()
            await asyncio.sleep(0.05)
            assert ble.sync_calls == 1

            # 3. Another presence check while NOT missed does NOT trigger an extra sync
            await daemon.run_presence_check()
            await asyncio.sleep(0.05)
            assert ble.sync_calls == 1
        finally:
            daemon.request_stop()
            await sync_task

    asyncio.run(_scenario())


def test_daemon_dynamically_discovers_multi_user_assignments(tmp_path: Path) -> None:
    """Watches added to multiple profiles are discovered and synced under their user_id."""
    repo = WatchRepository(build_engine(db_url="sqlite:///:memory:"))
    u1 = repo.create_user("Alex", "alex")
    u2 = repo.create_user("Sam", "sam")
    mac1 = "AA:BB:CC:DD:EE:01"
    mac2 = "AA:BB:CC:DD:EE:02"
    repo.assign_device(mac1, u1.user_id, device_name="HK13_A")
    repo.assign_device(mac2, u2.user_id, device_name="HK13_B")

    synced_pairs: list[tuple[str | None, int | None]] = []
    published_slugs: list[str | None] = []

    class MultiFakeBLE(FakeBLEOps):
        async def scan_presence(
            self, *, device_mac: str | None = None, device_name: str | None = None
        ):
            return PresenceResult(detected=True, rssi=-55, address=device_mac, checked_at_utc=100)

        async def sync_watch(
            self,
            repo: WatchRepository,
            *,
            device_mac: str | None = None,
            device_name: str | None = None,
            os_address: str | None = None,
            user_id: int | None = None,
            assignment_id: int | None = None,
        ) -> SyncResult:
            synced_pairs.append((device_mac, user_id))
            return SyncResult(
                run_id=len(synced_pairs), device_mac=device_mac or MAC, status="completed"
            )

    class MultiFakeMQTT(FakeMQTTBridge):
        def publish_presence(
            self, presence: PresenceResult, *, profile_slug: str | None = None
        ) -> None:
            published_slugs.append(profile_slug)
            super().publish_presence(presence)

        def publish_snapshot(
            self, snapshot: WatchStateSnapshot, *, profile_slug: str | None = None
        ) -> None:
            super().publish_snapshot(snapshot)

    settings = SyncServerSettings(
        watch_mac=MAC, db_url="sqlite:///:memory:", heartbeat_path=tmp_path / "hb"
    )
    daemon = WatchSyncDaemon(
        settings=settings, repo=repo, ble_ops=MultiFakeBLE(), mqtt_bridge=MultiFakeMQTT()
    )

    async def _run() -> None:
        await daemon.run_presence_check()
        assert await daemon.run_sync_cycle() is True

    asyncio.run(_run())
    assert synced_pairs == [(mac1, u1.user_id), (mac2, u2.user_id)]
    assert published_slugs == ["alex", "sam"]
