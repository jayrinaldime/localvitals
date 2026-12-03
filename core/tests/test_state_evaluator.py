"""Unit tests for offline DB-to-MQTT watch state evaluation."""

from __future__ import annotations

from core.analytics.state_evaluator import DefaultStateThresholds, evaluate_watch_snapshot
from core.db.connection import build_engine
from core.db.models import (
    Activity15m,
    BatteryReading,
    DailyActivitySummary,
    Device,
    HeartRate5m,
    PointMeasurement,
    SleepSession,
    SpO2Hourly,
    Stress30m,
    SyncRun,
)
from core.db.repository import WatchRepository

MAC = "AA:BB:CC:DD:EE:FF"


def _make_repo() -> WatchRepository:
    engine = build_engine(db_url="sqlite:///:memory:")
    repo = WatchRepository(engine)
    user = repo.create_user("Default", "default")
    with repo.session() as session:
        session.add(
            Device(
                device_mac=MAC,
                name="HK13_XXXX",
                first_seen_utc=1_700_000_000,
                last_seen_utc=1_700_000_000,
            )
        )
        session.commit()
    repo.assign_device(MAC, user.user_id)
    return repo


def test_battery_alerts_and_worn_derivation() -> None:
    repo = _make_repo()
    settings = DefaultStateThresholds(low_battery_pct=10, worn_max_age_min=40)
    now = 1_700_010_000

    # Case 1: 8% battery, not charging, recent HR -> low_battery=True, full_charge=False, worn=True
    with repo.session() as session:
        session.add(
            BatteryReading(
                device_mac=MAC, recorded_ts_utc=now - 60, level_pct=8, is_charging=0, source="sync"
            )
        )
        session.add(
            HeartRate5m(
                user_id=1,
                source_device_mac=MAC,
                local_date="2026-11-29",
                slot_index=10,
                bucket_ts_utc=now - 300,
                tz_offset_min=540,
                bpm=72,
            )
        )
        session.commit()
        snap = evaluate_watch_snapshot(session, MAC, now, settings)

    assert snap.battery_pct == 8
    assert snap.is_charging is False
    assert snap.low_battery is True
    assert snap.full_charge is False
    assert snap.worn is True
    assert snap.latest_hr_bpm == 72

    # Case 2: 100% battery, charging -> low_battery=False, full_charge=True, worn=False
    with repo.session() as session:
        session.add(
            BatteryReading(
                device_mac=MAC,
                recorded_ts_utc=now + 60,
                level_pct=100,
                is_charging=1,
                source="sync",
            )
        )
        session.commit()
        snap2 = evaluate_watch_snapshot(session, MAC, now + 120, settings)

    assert snap2.battery_pct == 100
    assert snap2.is_charging is True
    assert snap2.low_battery is False
    assert snap2.full_charge is True
    assert snap2.worn is False
    assert snap2.worn_attributes["reason"] == "charging"


def test_stale_hr_marks_watch_unworn() -> None:
    repo = _make_repo()
    settings = DefaultStateThresholds(worn_max_age_min=40)
    now = 1_700_010_000

    with repo.session() as session:
        session.add(
            BatteryReading(
                device_mac=MAC, recorded_ts_utc=now - 60, level_pct=65, is_charging=0, source="sync"
            )
        )
        session.add(
            HeartRate5m(
                user_id=1,
                source_device_mac=MAC,
                local_date="2026-11-29",
                slot_index=10,
                bucket_ts_utc=now - 3600,  # 60 min old > 40 min threshold
                tz_offset_min=540,
                bpm=68,
            )
        )
        session.commit()
        snap = evaluate_watch_snapshot(session, MAC, now, settings)

    assert snap.worn is False
    assert snap.worn_attributes["reason"] == "stale_hr"


def test_biometrics_sleep_activity_and_sync_status() -> None:
    repo = _make_repo()
    settings = DefaultStateThresholds(
        sleep_recent_window_min=45,
        activity_recent_window_min=45,
        activity_step_threshold=20,
    )
    now = 1_700_020_000

    with repo.session() as session:
        session.add(
            Stress30m(
                user_id=1,
                source_device_mac=MAC,
                local_date="2026-11-29",
                slot_index=20,
                bucket_ts_utc=now - 600,
                tz_offset_min=540,
                stress_value=64,
            )
        )
        session.add(
            SpO2Hourly(
                user_id=1,
                source_device_mac=MAC,
                local_date="2026-11-29",
                hour_index=10,
                bucket_ts_utc=now - 1800,
                tz_offset_min=540,
                min_spo2=96,
                max_spo2=99,
            )
        )
        session.add(
            PointMeasurement(
                user_id=1,
                source_device_mac=MAC,
                metric_type="hr",
                measured_ts_utc=now - 120,
                source="live_ble",
                tz_offset_min=540,
                value=88.0,
            )
        )
        session.add(
            SleepSession(
                user_id=1,
                source_device_mac=MAC,
                local_date="2026-11-29",
                is_nap=0,
                start_ts_utc=now - 25200,
                end_ts_utc=now - 600,
                tz_offset_min=540,
                total_min=410,
                deep_min=110,
                light_min=220,
                rem_min=65,
                awake_min=15,
                protocol_version="bigdata_0x27",
                segments_sha256="abc123",
            )
        )
        session.add(
            Activity15m(
                user_id=1,
                source_device_mac=MAC,
                local_date="2026-11-29",
                slot_index=40,
                bucket_ts_utc=now - 900,
                tz_offset_min=540,
                steps=145,
                calories=12,
                distance_m=110,
            )
        )
        session.add(
            DailyActivitySummary(
                user_id=1,
                source_device_mac=MAC,
                local_date="2026-11-29",
                total_steps=4200,
                running_steps=300,
                calories=210,
                distance_m=3100,
                active_seconds=1800,
                updated_utc=now - 300,
            )
        )
        session.add(
            SyncRun(
                device_mac=MAC,
                started_utc=now - 180,
                finished_utc=now - 150,
                status="completed",
                tz_offset_min=540,
                lookback_days=2,
            )
        )
        session.commit()
        snap = evaluate_watch_snapshot(session, MAC, now, settings)

    assert snap.latest_hr_bpm == 88
    assert snap.latest_hr_source == "live_ble"
    assert snap.latest_stress == 64
    assert snap.latest_stress_zone == "medium"
    assert snap.latest_spo2 == 99
    assert snap.latest_spo2_min == 96
    assert snap.latest_spo2_max == 99
    assert snap.sleep_detected is True
    assert snap.sleep_attributes["total_min"] == 410
    assert snap.activity_detected is True
    assert snap.activity_attributes["slot_steps"] == 145
    assert snap.activity_attributes["daily_total_steps"] == 4200
    assert snap.last_sync_status == "completed"
    assert snap.last_sync_ts_utc == now - 150
