"""Tests for Energy Score time-capping, unworn gaps, and multi-day sync backfill."""

from __future__ import annotations

import asyncio
import datetime
from collections.abc import Callable
from pathlib import Path

from core.analytics.energy_score import compute_energy_score_for_date
from core.ble.framer import build_16b_cmd
from core.db.repository import WatchRepository
from core.protocol.constants import CMD_CAPS_EXT, CMD_HR_HISTORY, CMD_SET_TIME
from core.schemas import DeviceInfoDTO, EnergyScore5mDTO, HeartRate5mDTO
from core.sync.engine import SyncEngine

MAC = "AA:BB:CC:DD:EE:FF"


def test_energy_score_stops_at_current_slot_for_today_and_prunes_future(tmp_path: Path) -> None:
    repo = WatchRepository.from_config(db_path=tmp_path / "energy.db")
    user = repo.create_user("Default", "default")
    repo.upsert_device(DeviceInfoDTO(device_mac=MAC, name="HK13_XXXX"))
    repo.assign_device(MAC, user.user_id, device_name="HK13_XXXX")

    # Simulate local time 11:52 on 2026-11-29 -> slot (11*60 + 52) // 5 = 142 (143 slots: 0..142)
    now_local = datetime.datetime(2026, 11, 29, 11, 52, 0).astimezone()
    now_ts = int(now_local.timestamp())

    # Pre-seed a stale future slot (23:55, slot 287) as if computed before this fix
    repo.upsert_energy_scores(
        [
            EnergyScore5mDTO(
                user_id=user.user_id,
                local_date="2026-11-29",
                slot_index=287,
                score=35,
                delta=-0.06,
                driver="awake_baseline",
                computed_utc=now_ts - 600,
            )
        ]
    )

    dtos, _ = compute_energy_score_for_date(repo, user.user_id, "2026-11-29", computed_utc=now_ts)
    assert len(dtos) == 143
    assert dtos[-1].slot_index == 142

    stored = repo.read_table_df(
        "energy_scores_5m", user_id=user.user_id, date_from="2026-11-29", date_to="2026-11-29"
    )
    assert len(stored) == 143
    assert int(stored["slot_index"].max()) == 142

    # Past date still computes all 288 slots
    past_dtos, _ = compute_energy_score_for_date(
        repo, user.user_id, "2026-11-28", computed_utc=now_ts
    )
    assert len(past_dtos) == 288
    assert past_dtos[-1].slot_index == 287


def test_energy_score_continues_past_unworn_gap(tmp_path: Path) -> None:
    """A 30-min unworn gap in HR does not truncate energy score for the rest of the day."""
    repo = WatchRepository.from_config(db_path=tmp_path / "energy_gap.db")
    user = repo.create_user("Default", "default")
    repo.upsert_device(DeviceInfoDTO(device_mac=MAC, name="HK13_XXXX"))
    repo.assign_device(MAC, user.user_id, device_name="HK13_XXXX")

    day_start = int(datetime.datetime(2026, 12, 2, 0, 0, tzinfo=datetime.UTC).timestamp())
    # HR present for slots 0..259 and 266..287 (30-min gap at 21:40..22:10)
    hr_records = [
        HeartRate5mDTO(
            device_mac=MAC,
            local_date="2026-12-02",
            slot_index=slot,
            bucket_ts_utc=day_start + slot * 300,
            tz_offset_min=0,
            bpm=68,
        )
        for slot in (*range(0, 260), *range(266, 288))
    ]
    repo.upsert_heart_rate_5m(
        hr_records, fetched_raw=len(hr_records), skipped_invalid=0, user_id=user.user_id
    )

    now_local = datetime.datetime(2026, 12, 3, 1, 0, 0).astimezone()
    dtos, _ = compute_energy_score_for_date(
        repo, user.user_id, "2026-12-02", computed_utc=int(now_local.timestamp())
    )
    assert len(dtos) == 288
    assert dtos[-1].slot_index == 287


class _MinimalHRTransport:
    """Minimal mock BLE transport serving handshake + 5m HR history for today & yesterday."""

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
        raise AssertionError(f"Unexpected cmd 0x{cmd_id:02X}")

    async def send_16b_multi(
        self,
        cmd_id: int,
        payload: bytes,
        on_packet: Callable[[bytes], bool],
        timeout: float = 10.0,
    ) -> list[bytes]:
        assert cmd_id == CMD_HR_HISTORY
        raw_list = [
            build_16b_cmd(cmd_id, bytes([0x00, 2, 5])),
            build_16b_cmd(cmd_id, bytes([0x01, 0, 0, 0, 0, 62, 64, 66, 0, 0, 0, 0, 0, 0])),
        ]
        for pkt in raw_list:
            if on_packet(pkt):
                break
        return raw_list

    async def send_bigdata(self, bd_cmd: int, payload: bytes = b"", timeout: float = 15.0):
        raise AssertionError(f"Unexpected bigdata 0x{bd_cmd:02X}")


def test_sync_after_midnight_backfills_incomplete_past_days_energy(tmp_path: Path) -> None:
    """Syncing at 01:00 on day D+1 completes yesterday's and older incomplete energy scores."""
    repo = WatchRepository.from_config(db_path=tmp_path / "midnight_sync.db")
    user = repo.create_user("Default", "default")
    repo.upsert_device(DeviceInfoDTO(device_mac=MAC, name="HK13_XXXX"))
    repo.assign_device(MAC, user.user_id, device_name="HK13_XXXX")

    # Simulate day D-1 (2026-12-01) synced last at 22:50 -> only 275 energy slots
    t_dec1 = int(datetime.datetime(2026, 12, 1, 22, 50, 0).astimezone().timestamp())
    repo.upsert_heart_rate_5m(
        [
            HeartRate5mDTO(
                device_mac=MAC,
                local_date="2026-12-01",
                slot_index=287,
                bucket_ts_utc=t_dec1,
                tz_offset_min=0,
                bpm=65,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=user.user_id,
    )
    compute_energy_score_for_date(repo, user.user_id, "2026-12-01", computed_utc=t_dec1)

    # Simulate day D (2026-12-02) synced last at 23:40 -> only 285 energy slots
    t_dec2 = int(datetime.datetime(2026, 12, 2, 23, 40, 0).astimezone().timestamp())
    repo.upsert_heart_rate_5m(
        [
            HeartRate5mDTO(
                device_mac=MAC,
                local_date="2026-12-02",
                slot_index=284,
                bucket_ts_utc=t_dec2,
                tz_offset_min=0,
                bpm=66,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=user.user_id,
    )
    compute_energy_score_for_date(repo, user.user_id, "2026-12-02", computed_utc=t_dec2)

    assert repo.get_incomplete_energy_dates(user.user_id, "2026-12-03") == [
        "2026-12-01",
        "2026-12-02",
    ]

    # Now sync at 01:00 on 2026-12-03
    now_dec3 = datetime.datetime(2026, 12, 3, 1, 0, 0).astimezone()
    engine = SyncEngine(repo, MAC)
    res = asyncio.run(
        engine.run_sync(
            _MinimalHRTransport(),
            lookback_days=2,
            domains=["hr_5m"],
            compute_energy=True,
            now_local=now_dec3,
        )
    )
    assert res.status == "completed"

    # Both past days now have full 288 slots (0..287)
    dec1_df = repo.read_table_df(
        "energy_scores_5m", user_id=user.user_id, date_from="2026-12-01", date_to="2026-12-01"
    )
    dec2_df = repo.read_table_df(
        "energy_scores_5m", user_id=user.user_id, date_from="2026-12-02", date_to="2026-12-02"
    )
    dec3_df = repo.read_table_df(
        "energy_scores_5m", user_id=user.user_id, date_from="2026-12-03", date_to="2026-12-03"
    )
    assert len(dec1_df) == 288 and int(dec1_df["slot_index"].max()) == 287
    assert len(dec2_df) == 288 and int(dec2_df["slot_index"].max()) == 287
    # Today (01:00) is still capped at slot 12 (0..12 = 13 slots)
    assert len(dec3_df) == 13 and int(dec3_df["slot_index"].max()) == 12
    # And no incomplete past dates remain
    assert repo.get_incomplete_energy_dates(user.user_id, "2026-12-03") == []
