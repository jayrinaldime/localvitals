"""Unit tests for desired-vs-actual watch sensor config sync and drift repair."""

from __future__ import annotations

import asyncio
import datetime
from collections.abc import Callable

from core.ble.framer import BigDataFrame, build_16b_cmd
from core.db.repository import WatchRepository
from core.protocol.constants import (
    CMD_CAPS_EXT,
    CMD_HR_CONFIG,
    CMD_HRV_CONFIG,
    CMD_SET_TIME,
    CMD_SPO2_CONFIG,
    CMD_STRESS_CONFIG,
)
from core.protocol.settings import (
    CONFIG_KEY_HR,
    CONFIG_KEY_HRV,
    CONFIG_KEY_SPO2,
    CONFIG_KEY_STRESS,
)
from core.queries.device import query_watch_config
from core.sync.engine import SyncEngine

MAC = "AA:BB:CC:DD:EE:FF"


class StatefulConfigTransport:
    """Mock BLE transport maintaining mutable watch sensor config registers."""

    def __init__(self) -> None:
        self.hr_enabled = True
        self.hr_interval = 10
        self.hr_low = 0
        self.hr_high = 0
        self.hr_warn = 2
        self.spo2_enabled = False
        self.stress_enabled = True
        self.hrv_enabled = False
        self.write_calls: list[tuple[int, bytes]] = []

    @property
    def address(self) -> str:
        return "00000000-0000-0000-0000-000000000000"

    @property
    def device_name(self) -> str:
        return "HK13_XXXX"

    async def read_device_info(self) -> tuple[str | None, str | None]:
        return "HK13_1.00.10_260902", "HK13_V1.0"

    async def send_16b_fire_and_forget(self, cmd_id: int, payload: bytes = b"") -> bytes:
        return build_16b_cmd(cmd_id, payload)

    async def send_16b_single(
        self, cmd_id: int, payload: bytes = b"", timeout: float = 10.0
    ) -> bytes:
        if cmd_id == CMD_SET_TIME:
            return bytes.fromhex("01 00 00 01 12 00 00 00 00 01 00 20 00 00 30 65")
        if cmd_id == CMD_CAPS_EXT:
            return bytes.fromhex("3c 00 40 00 20 00 00 00 00 00 00 00 00 00 00 9c")
        if cmd_id == CMD_HR_CONFIG:
            if payload and payload[0] == 0x02:
                self.write_calls.append((cmd_id, payload))
                self.hr_enabled = payload[1] == 0x01
                self.hr_interval = payload[2]
                self.hr_low = payload[4]
                self.hr_high = payload[5]
                self.hr_warn = payload[6]
            return build_16b_cmd(
                CMD_HR_CONFIG,
                bytes(
                    [
                        0x01,
                        0x01 if self.hr_enabled else 0x02,
                        self.hr_interval,
                        5,
                        self.hr_low,
                        self.hr_high,
                        self.hr_warn,
                    ]
                ),
            )
        if cmd_id == CMD_SPO2_CONFIG:
            if payload and payload[0] == 0x02:
                self.write_calls.append((cmd_id, payload))
                self.spo2_enabled = payload[1] == 0x01
            return build_16b_cmd(CMD_SPO2_CONFIG, bytes([0x01, 0x01 if self.spo2_enabled else 0]))
        if cmd_id == CMD_STRESS_CONFIG:
            if payload and payload[0] == 0x02:
                self.write_calls.append((cmd_id, payload))
                self.stress_enabled = payload[1] == 0x01
            return build_16b_cmd(
                CMD_STRESS_CONFIG, bytes([0x01, 0x01 if self.stress_enabled else 0])
            )
        if cmd_id == CMD_HRV_CONFIG:
            if payload and payload[0] == 0x02:
                self.write_calls.append((cmd_id, payload))
                self.hrv_enabled = payload[1] == 0x01
            return build_16b_cmd(
                CMD_HRV_CONFIG, bytes([0x01, 0x01 if self.hrv_enabled else 0, 0x00, 30])
            )
        raise AssertionError(f"Unexpected cmd 0x{cmd_id:02X}")

    async def send_16b_multi(
        self,
        cmd_id: int,
        payload: bytes,
        on_packet: Callable[[bytes], bool],
        timeout: float = 10.0,
    ) -> list[bytes]:
        return []

    async def send_bigdata(
        self, bd_cmd: int, payload: bytes = b"", timeout: float = 15.0
    ) -> BigDataFrame:
        raise AssertionError("Unexpected BigData call")


def test_sync_configs_reads_applies_pending_and_repairs_drift() -> None:
    repo = WatchRepository.from_config(db_url="sqlite:///:memory:")
    user = repo.create_user("Default", "default")
    repo.assign_device(MAC, user.user_id, device_name="HK13_XXXX")
    engine = SyncEngine(repo, MAC)
    transport = StatefulConfigTransport()
    now = datetime.datetime(2026, 11, 28, 12, 0, tzinfo=datetime.UTC)

    # 1. Initial sync with no desired configs -> reads actuals, 0 BLE writes
    res1 = asyncio.run(
        engine.run_sync(transport, domains=("configs",), compute_energy=False, now_local=now)
    )
    assert res1.status == "completed"
    assert transport.write_calls == []
    assert res1.domain_stats[0].inserted == 4

    with repo.session() as sess:
        snap1 = query_watch_config(sess)
        assert snap1.overall_status == "unconfigured"
        assert snap1.hr_continuous.actual is not None
        assert snap1.hr_continuous.actual.interval_min == 10
        assert snap1.spo2_timed.actual is not None
        assert snap1.spo2_timed.actual.enabled is False

    # 2. Save desired configs (change HR to 5m with warnings, enable SpO2 & HRV, keep Stress ON)
    repo.upsert_desired_device_config(
        MAC,
        CONFIG_KEY_HR,
        {
            "enabled": True,
            "interval_min": 5,
            "low_hr_threshold": 45,
            "high_hr_threshold": 160,
            "warning_switch": 1,
        },
        now_utc=1000,
    )
    repo.upsert_desired_device_config(MAC, CONFIG_KEY_SPO2, {"enabled": True}, now_utc=1000)
    repo.upsert_desired_device_config(MAC, CONFIG_KEY_STRESS, {"enabled": True}, now_utc=1000)
    repo.upsert_desired_device_config(MAC, CONFIG_KEY_HRV, {"enabled": True}, now_utc=1000)

    with repo.session() as sess:
        snap2 = query_watch_config(sess)
        assert snap2.overall_status == "pending"
        assert snap2.pending_count == 3
        assert snap2.stress_continuous.status == "synced"

    # 3. Run sync -> pushes only the 3 differing configs (not Stress)
    res2 = asyncio.run(
        engine.run_sync(transport, domains=("configs",), compute_energy=False, now_local=now)
    )
    assert res2.status == "completed"
    written_cmds = [cmd for cmd, _ in transport.write_calls]
    assert written_cmds == [CMD_HR_CONFIG, CMD_SPO2_CONFIG, CMD_HRV_CONFIG]
    assert transport.hr_interval == 5
    assert transport.hr_low == 45
    assert transport.hr_high == 160
    assert transport.hr_warn == 1
    assert transport.spo2_enabled is True
    assert transport.hrv_enabled is True

    with repo.session() as sess:
        snap3 = query_watch_config(sess)
        assert snap3.overall_status == "synced"
        assert snap3.pending_count == 0
        assert snap3.drift_count == 0
        assert snap3.hr_continuous.applied_utc is not None

    # 4. Subsequent sync when already synced -> 0 BLE writes
    transport.write_calls.clear()
    res3 = asyncio.run(
        engine.run_sync(transport, domains=("configs",), compute_energy=False, now_local=now)
    )
    assert res3.status == "completed"
    assert transport.write_calls == []
    assert res3.domain_stats[0].unchanged == 4

    # 5. Simulate watch reboot / drift (watch resets HR interval to 30 and disables SpO2)
    transport.hr_interval = 30
    transport.spo2_enabled = False

    # Running sync detects drift and repairs both automatically
    res4 = asyncio.run(
        engine.run_sync(transport, domains=("configs",), compute_energy=False, now_local=now)
    )
    assert res4.status == "completed"
    assert [cmd for cmd, _ in transport.write_calls] == [CMD_HR_CONFIG, CMD_SPO2_CONFIG]
    assert transport.hr_interval == 5
    assert transport.spo2_enabled is True
    with repo.session() as sess:
        snap4 = query_watch_config(sess)
        assert snap4.overall_status == "synced"
