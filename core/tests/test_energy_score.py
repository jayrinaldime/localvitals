"""Tests for Energy Score time-capping on today vs past dates."""

from __future__ import annotations

import datetime
from pathlib import Path

from core.analytics.energy_score import compute_energy_score_for_date
from core.db.repository import WatchRepository
from core.schemas import DeviceInfoDTO, EnergyScore5mDTO

MAC = "AA:BB:CC:DD:EE:FF"


def test_energy_score_stops_at_current_slot_for_today_and_prunes_future(tmp_path: Path) -> None:
    repo = WatchRepository.from_config(db_path=tmp_path / "energy.db")
    repo.upsert_device(DeviceInfoDTO(device_mac=MAC, name="HK13_XXXX"))

    # Simulate local time 11:52 on 2026-11-29 -> slot (11*60 + 52) // 5 = 142 (143 slots: 0..142)
    now_local = datetime.datetime(2026, 11, 29, 11, 52, 0).astimezone()
    now_ts = int(now_local.timestamp())

    # Pre-seed a stale future slot (23:55, slot 287) as if computed before this fix
    repo.upsert_energy_scores(
        [
            EnergyScore5mDTO(
                device_mac=MAC,
                local_date="2026-11-29",
                slot_index=287,
                score=35,
                delta=-0.06,
                driver="awake_baseline",
                computed_utc=now_ts - 600,
            )
        ]
    )

    dtos, _ = compute_energy_score_for_date(repo, MAC, "2026-11-29", computed_utc=now_ts)
    assert len(dtos) == 143
    assert dtos[-1].slot_index == 142

    stored = repo.read_table_df(
        "energy_scores_5m", device_mac=MAC, date_from="2026-11-29", date_to="2026-11-29"
    )
    assert len(stored) == 143
    assert int(stored["slot_index"].max()) == 142

    # Past date still computes all 288 slots
    past_dtos, _ = compute_energy_score_for_date(repo, MAC, "2026-11-28", computed_utc=now_ts)
    assert len(past_dtos) == 288
    assert past_dtos[-1].slot_index == 287
