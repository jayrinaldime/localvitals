"""Strict deduplication & idempotent upsert tests against SQLAlchemy ORM repository."""

from __future__ import annotations

import datetime
from pathlib import Path

from core.db.repository import WatchRepository
from core.db.verifier import verify_database
from core.protocol.sleep import parse_sleep_bigdata
from core.schemas import (
    Activity15mDTO,
    DeviceInfoDTO,
    HeartRate5mDTO,
    PointMeasurementDTO,
)

MAC = "AA:BB:CC:DD:EE:FF"


def _make_repo(tmp_path: Path) -> WatchRepository:
    repo = WatchRepository.from_config(db_path=tmp_path / "test_dedup.db")
    user = repo.create_user("Default", "default")
    repo.upsert_device(DeviceInfoDTO(device_mac=MAC, name="HK13_XXXX"))
    repo.assign_device(MAC, user.user_id, device_name="HK13_XXXX")
    return repo


def test_bucket_reinsertion_produces_zero_duplicates(tmp_path: Path) -> None:
    repo = _make_repo(tmp_path)
    hr_batch = [
        HeartRate5mDTO(
            device_mac=MAC,
            local_date="2026-11-28",
            slot_index=i,
            bucket_ts_utc=1_764_288_000 + i * 300,
            tz_offset_min=540,
            bpm=65 + i,
        )
        for i in range(10)
    ]

    s1 = repo.upsert_heart_rate_5m(hr_batch, fetched_raw=10, skipped_invalid=0)
    assert s1.inserted == 10 and s1.updated == 0 and s1.unchanged == 0

    # Exact duplicate batch -> 0 inserted, 0 updated, 10 unchanged
    s2 = repo.upsert_heart_rate_5m(hr_batch, fetched_raw=10, skipped_invalid=0)
    assert s2.inserted == 0 and s2.updated == 0 and s2.unchanged == 10

    df = repo.read_table_df("heart_rate_5m", device_mac=MAC)
    assert len(df) == 10


def test_in_progress_activity_bucket_updates_in_place(tmp_path: Path) -> None:
    repo = _make_repo(tmp_path)
    slot_v1 = Activity15mDTO(
        device_mac=MAC,
        local_date="2026-11-28",
        slot_index=40,
        bucket_ts_utc=1_764_324_000,
        tz_offset_min=540,
        steps=120,
        calories=8,
        distance_m=90,
    )
    slot_v2 = slot_v1.model_copy(update={"steps": 340, "calories": 22, "distance_m": 250})

    s1 = repo.upsert_activity_15m([slot_v1], fetched_raw=1, skipped_invalid=0)
    assert s1.inserted == 1

    s2 = repo.upsert_activity_15m([slot_v2], fetched_raw=1, skipped_invalid=0)
    assert s2.inserted == 0 and s2.updated == 1 and s2.unchanged == 0

    df = repo.read_table_df("activity_15m", device_mac=MAC)
    assert len(df) == 1
    assert int(df.iloc[0]["steps"]) == 340


def test_sleep_session_dedup_and_extension_replaces_segments(tmp_path: Path) -> None:
    repo = _make_repo(tmp_path)
    # Initial sleep session: 2 segments (60m deep + 60m light = 120m ending at 06:00 -> starts 04:00)
    b1 = (
        bytes([1, 0, 8])
        + (240).to_bytes(2, "little")
        + (360).to_bytes(2, "little")
        + bytes([1, 60, 2, 60])
    )
    sess1, _, _ = parse_sleep_bigdata(MAC, b1, datetime.date(2026, 11, 28), tz_offset_min=540)

    r1 = repo.upsert_sleep_sessions(sess1, fetched_raw=1, skipped_invalid=0)
    assert r1.inserted == 1

    # Re-sync same session -> unchanged
    r2 = repo.upsert_sleep_sessions(sess1, fetched_raw=1, skipped_invalid=0)
    assert r2.inserted == 0 and r2.updated == 0 and r2.unchanged == 1

    # User sleeps another 60m REM -> same start (04:00), extended end (07:00), 3 segments
    b2 = (
        bytes([1, 0, 10])
        + (240).to_bytes(2, "little")
        + (420).to_bytes(2, "little")
        + bytes([1, 60, 2, 60, 3, 60])
    )
    sess2, _, _ = parse_sleep_bigdata(MAC, b2, datetime.date(2026, 11, 28), tz_offset_min=540)
    r3 = repo.upsert_sleep_sessions(sess2, fetched_raw=1, skipped_invalid=0)
    assert r3.inserted == 0 and r3.updated == 1

    assert len(repo.read_table_df("sleep_sessions", device_mac=MAC)) == 1
    assert len(repo.read_table_df("sleep_segments")) == 3


def test_point_measurements_dedup_and_verify_passes(tmp_path: Path) -> None:
    repo = _make_repo(tmp_path)
    pt = PointMeasurementDTO(
        device_mac=MAC,
        metric_type="spo2",
        measured_ts_utc=1_764_330_000,
        tz_offset_min=540,
        value=98.0,
        source="manual_history",
    )
    s1 = repo.upsert_point_measurements([pt, pt], fetched_raw=2, skipped_invalid=0)
    assert s1.inserted == 1
    s2 = repo.upsert_point_measurements([pt], fetched_raw=1, skipped_invalid=0)
    assert s2.inserted == 0 and s2.unchanged == 1

    report = verify_database(repo)
    assert report.passed is True
    assert sum(report.duplicate_violations.values()) == 0
