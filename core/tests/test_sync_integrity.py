"""End-to-end SyncEngine tests with mock BLE transport, partial failure recovery, Pandas analytics, and export."""

from __future__ import annotations

import asyncio
import datetime
from collections.abc import Callable
from pathlib import Path

from core.analytics.energy_score import build_daily_summary
from core.ble.framer import BigDataFrame, build_16b_cmd, build_bigdata_cmd
from core.db.repository import WatchRepository
from core.db.verifier import verify_database
from core.protocol.bcd import to_bcd
from core.protocol.constants import (
    BD_HOURLY_SPO2,
    BD_MANUAL_HR,
    BD_MANUAL_SPO2,
    BD_NAP,
    BD_SLEEP,
    CMD_BATTERY,
    CMD_CAPS_EXT,
    CMD_HR_CONFIG,
    CMD_HR_HISTORY,
    CMD_HRV_CONFIG,
    CMD_HRV_HISTORY,
    CMD_SET_TIME,
    CMD_SPO2_CONFIG,
    CMD_STEP_DETAILS,
    CMD_STRESS_CONFIG,
    CMD_STRESS_HISTORY,
    CMD_TODAY_TOTALS,
)
from core.sync.engine import SyncEngine

MAC = "AA:BB:CC:DD:EE:FF"


class MockWatchTransport:
    """Deterministic mock BLE transport returning realistic HK13_XXXX payloads."""

    def __init__(self, fail_on_cmd: int | None = None) -> None:
        self.fail_on_cmd = fail_on_cmd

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
        if self.fail_on_cmd == cmd_id:
            raise RuntimeError("Simulated BLE disconnect")
        if cmd_id == CMD_SET_TIME:
            return bytes.fromhex("01 00 00 01 12 00 00 00 00 01 00 20 00 00 30 65")
        if cmd_id == CMD_CAPS_EXT:
            return bytes.fromhex("3c 00 40 00 20 00 00 00 00 00 00 00 00 00 00 9c")
        if cmd_id == CMD_BATTERY:
            return build_16b_cmd(
                CMD_BATTERY, bytes([8, 0])
            )  # 8% not charging -> triggers low battery alert
        if cmd_id == CMD_HR_CONFIG:
            return build_16b_cmd(CMD_HR_CONFIG, bytes([0x01, 0x01, 5, 5, 0, 0, 2]))
        if cmd_id == CMD_SPO2_CONFIG:
            return build_16b_cmd(CMD_SPO2_CONFIG, bytes([0x01, 0x01]))
        if cmd_id == CMD_STRESS_CONFIG:
            return build_16b_cmd(CMD_STRESS_CONFIG, bytes([0x01, 0x01]))
        if cmd_id == CMD_HRV_CONFIG:
            return build_16b_cmd(CMD_HRV_CONFIG, bytes([0x01, 0x01, 0x00, 30]))
        if cmd_id == CMD_TODAY_TOTALS:
            p = (
                (2500).to_bytes(3, "big")
                + (200).to_bytes(3, "big")
                + (120).to_bytes(3, "big")
                + (1800).to_bytes(3, "big")
                + (35).to_bytes(2, "big")
            )
            return build_16b_cmd(CMD_TODAY_TOTALS, p)
        raise AssertionError(f"Unexpected single cmd 0x{cmd_id:02X}")

    async def send_16b_multi(
        self,
        cmd_id: int,
        payload: bytes,
        on_packet: Callable[[bytes], bool],
        timeout: float = 10.0,
    ) -> list[bytes]:
        if self.fail_on_cmd == cmd_id:
            raise RuntimeError("Simulated BLE disconnect mid-sync")
        pkts: list[bytes] = []
        if cmd_id == CMD_STEP_DETAILS:
            day_offset = payload[0]
            if day_offset == 0:
                raw_list = [
                    build_16b_cmd(cmd_id, bytes([0xF0, 0x00, 0x00])),
                    build_16b_cmd(
                        cmd_id,
                        bytes([to_bcd(26), to_bcd(11), to_bcd(28), 36, 0, 1])
                        + (45).to_bytes(2, "little")
                        + (850).to_bytes(2, "little")
                        + (620).to_bytes(2, "little"),
                    ),
                ]
            else:
                raw_list = [build_16b_cmd(cmd_id, bytes([0xFF]))]
        elif cmd_id == CMD_HR_HISTORY:
            raw_list = [
                build_16b_cmd(cmd_id, bytes([0x00, 3, 5])),
                build_16b_cmd(cmd_id, bytes([0x01, 0, 0, 0, 0, 60, 62, 65, 68, 70, 0, 0, 0, 0])),
                build_16b_cmd(cmd_id, bytes([0x02, 72, 74, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0])),
            ]
        elif cmd_id in (CMD_STRESS_HISTORY, CMD_HRV_HISTORY):
            day_offset = payload[0]
            if day_offset == 0:
                raw_list = [
                    build_16b_cmd(cmd_id, bytes([0x00, 3, 30])),
                    build_16b_cmd(cmd_id, bytes([0x01, 0, 28, 32, 40, 65])),
                    build_16b_cmd(cmd_id, bytes([0x02, 50, 30])),
                ]
            else:
                raw_list = [build_16b_cmd(cmd_id, bytes([0xFF]))]
        else:
            raw_list = [build_16b_cmd(cmd_id, bytes([0xFF]))]

        for pkt in raw_list:
            pkts.append(pkt)
            if not on_packet(pkt[1:15]):
                break
        return pkts

    async def send_bigdata(
        self, cmd_id: int, payload: bytes = b"", timeout: float = 15.0
    ) -> BigDataFrame:
        if self.fail_on_cmd == cmd_id:
            raise RuntimeError("Simulated BigData disconnect")
        if cmd_id == BD_SLEEP:
            data = (
                bytes([1, 0, 10])
                + (60).to_bytes(2, "little")
                + (420).to_bytes(2, "little")
                + bytes([1, 120, 2, 180, 3, 60])
            )
        elif cmd_id == BD_NAP:
            data = b""
        elif cmd_id == BD_HOURLY_SPO2:
            rec = bytearray(49)
            rec[0] = 0
            rec[1 + 7 * 2] = 99
            rec[2 + 7 * 2] = 96
            data = bytes(rec)
        elif cmd_id in (BD_MANUAL_HR, BD_MANUAL_SPO2):
            data = b""
        else:
            data = b""
        return BigDataFrame(cmd_id=cmd_id, payload=data, raw_frame=build_bigdata_cmd(cmd_id, data))


def test_full_sync_idempotency_and_analytics(tmp_path: Path) -> None:
    repo = WatchRepository.from_config(db_path=tmp_path / "watch.db")
    user = repo.create_user("Default", "default")
    repo.assign_device(MAC, user.user_id, device_name="HK13_XXXX")
    engine = SyncEngine(repo, MAC)
    anchor = datetime.datetime(
        2026, 11, 28, 12, 0, 0, tzinfo=datetime.timezone(datetime.timedelta(hours=9))
    )

    # First full sync
    res1 = asyncio.run(
        engine.run_sync(MockWatchTransport(), lookback_days=2, save_raw=True, now_local=anchor)
    )
    assert res1.status == "completed"
    assert not res1.errors
    assert len(res1.alerts) == 1 and res1.alerts[0].alert_type == "low_battery"

    # Immediate second sync -> zero duplicates, 0 inserts on historical domains
    res2 = asyncio.run(
        engine.run_sync(MockWatchTransport(), lookback_days=2, save_raw=False, now_local=anchor)
    )
    assert res2.status == "completed"
    by_domain = {s.domain: s for s in res2.domain_stats}
    for dom in (
        "daily_summary",
        "activity_15m",
        "hr_5m",
        "sleep",
        "spo2_hourly",
        "stress_30m",
        "hrv_30m",
    ):
        assert by_domain[dom].inserted == 0, f"Unexpected duplicate insert in {dom}"
        assert by_domain[dom].updated == 0, f"Unexpected update in {dom}"

    # Verify DB integrity & Pandas summary
    report = verify_database(repo)
    assert report.passed is True
    assert report.accounting_mismatches == 0

    summary = build_daily_summary(repo, user.user_id, "2026-11-28")
    assert summary["steps"] == 2500
    assert summary["sleep_total_min"] == 360
    assert summary["spo2_min"] == 96 and summary["spo2_max"] == 99
    assert summary["energy_latest"] is not None
    assert 1 <= int(summary["energy_latest"]) <= 100


def test_partial_sync_failure_and_clean_recovery(tmp_path: Path) -> None:
    repo = WatchRepository.from_config(db_path=tmp_path / "partial.db")
    user = repo.create_user("Default", "default")
    repo.assign_device(MAC, user.user_id, device_name="HK13_XXXX")
    engine = SyncEngine(repo, MAC)
    anchor = datetime.datetime(
        2026, 11, 28, 12, 0, 0, tzinfo=datetime.timezone(datetime.timedelta(hours=9))
    )

    # Simulate BLE disconnect on Stress (0x37)
    res_partial = asyncio.run(
        engine.run_sync(
            MockWatchTransport(fail_on_cmd=CMD_STRESS_HISTORY),
            lookback_days=1,
            now_local=anchor,
        )
    )
    assert res_partial.status == "partial"
    assert "stress" in res_partial.errors
    # Earlier domains (e.g. HR, sleep, steps) are durably committed
    assert len(repo.read_table_df("heart_rate_5m", device_mac=MAC)) == 7

    # Recovery sync completes Stress without duplicating earlier domains
    res_recover = asyncio.run(
        engine.run_sync(MockWatchTransport(), lookback_days=1, now_local=anchor)
    )
    assert res_recover.status == "completed"
    by_domain = {s.domain: s for s in res_recover.domain_stats}
    assert by_domain["hr_5m"].inserted == 0
    assert by_domain["stress_30m"].inserted == 6
    assert verify_database(repo).passed is True


def test_auto_lookback_bridges_unworn_gap_and_stops_at_existing_db_data(tmp_path: Path) -> None:
    """Auto mode bridges unworn/empty days until it reaches existing DB data or protocol ceiling."""

    class UnwornGapActivityTransport(MockWatchTransport):
        def __init__(self, active_offsets: set[int]) -> None:
            super().__init__()
            self.active_offsets = active_offsets
            self.queried_offsets: list[int] = []

        async def send_16b_multi(
            self,
            cmd_id: int,
            payload: bytes,
            on_packet: Callable[[bytes], bool],
            timeout: float = 10.0,
        ) -> list[bytes]:
            if cmd_id == CMD_STEP_DETAILS:
                day_offset = payload[0]
                self.queried_offsets.append(day_offset)
                if day_offset in self.active_offsets:
                    d = datetime.date(2026, 11, 28) - datetime.timedelta(days=day_offset)
                    raw_list = [
                        build_16b_cmd(cmd_id, bytes([0xF0, 0x00, 0x00])),
                        build_16b_cmd(
                            cmd_id,
                            bytes([to_bcd(d.year % 2000), to_bcd(d.month), to_bcd(d.day), 36, 0, 1])
                            + (30).to_bytes(2, "little")
                            + (500 + day_offset).to_bytes(2, "little")
                            + (350).to_bytes(2, "little"),
                        ),
                    ]
                else:
                    raw_list = [build_16b_cmd(cmd_id, bytes([0xFF]))]
                pkts: list[bytes] = []
                for pkt in raw_list:
                    pkts.append(pkt)
                    if not on_packet(pkt[1:15]):
                        break
                return pkts
            return await super().send_16b_multi(cmd_id, payload, on_packet, timeout=timeout)

    repo = WatchRepository.from_config(db_path=tmp_path / "gap.db")
    user = repo.create_user("Default", "default")
    repo.assign_device(MAC, user.user_id, device_name="HK13_XXXX")
    engine = SyncEngine(repo, MAC)
    anchor = datetime.datetime(
        2026, 11, 28, 12, 0, 0, tzinfo=datetime.timezone(datetime.timedelta(hours=9))
    )

    # Scenario: User didn't wear watch for 7 days (offsets 1..7 empty),
    # wore it 2 weeks ago (offset 14), and had synced 18 days ago (offset 18).
    # First seed day 18 in DB so latest_db_date = 2026-11-10.
    t_seed = UnwornGapActivityTransport(active_offsets={18})
    asyncio.run(
        engine.run_sync(
            t_seed,
            lookback_days=19,
            domains=["activity_15m"],
            compute_energy=False,
            now_local=anchor,
        )
    )
    assert len(repo.read_table_df("activity_15m", device_mac=MAC)) == 1

    # Now run auto sync (lookback_days=None): must bridge empty days 0..13, capture day 14,
    # and stop at day 18 (already in DB) instead of wasting queries on days 19..29!
    t_auto = UnwornGapActivityTransport(active_offsets={14, 18})
    res = asyncio.run(
        engine.run_sync(
            t_auto,
            lookback_days=None,
            domains=["activity_15m"],
            compute_energy=False,
            now_local=anchor,
        )
    )
    assert res.status == "completed"
    assert t_auto.queried_offsets == list(range(0, 19))  # Bridged 0..17 and stopped on 18!
    df = repo.read_table_df("activity_15m", device_mac=MAC)
    assert set(df["local_date"]) == {"2026-11-14", "2026-11-10"}
    assert res.domain_stats[0].inserted == 1
    assert res.domain_stats[0].unchanged == 1
    assert verify_database(repo).passed is True
