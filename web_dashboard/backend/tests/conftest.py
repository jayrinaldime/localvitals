"""Pytest fixtures for watch-viz backend tests including a 365-day synthetic SQLite DB."""

from __future__ import annotations

import datetime as dt
import math
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import Session

from core.db.models import (
    SCHEMA_VERSION,
    Activity15m,
    Base,
    BatteryReading,
    DailyActivitySummary,
    Device,
    DeviceAlert,
    DeviceAssignment,
    DeviceConfig,
    EnergyScore5m,
    HeartRate5m,
    HRV30m,
    SchemaMigration,
    SleepSegment,
    SleepSession,
    SpO2Hourly,
    Stress30m,
    SyncDomainLog,
    SyncRun,
    User,
)
from web_dashboard.config import VizSettings
from web_dashboard.main import create_app

MAC = "AA:BB:CC:DD:EE:FF"


@pytest.fixture(scope="session")
def synthetic_year_db(tmp_path_factory: pytest.TempPathFactory) -> Path:
    """Create a realistic 365-day SQLite DB (~105k HR rows) once per test session."""
    db_file = tmp_path_factory.mktemp("viz_db") / "year_health.db"
    engine = create_engine(f"sqlite:///{db_file}", future=True)
    Base.metadata.create_all(engine)

    anchor = dt.date(2026, 11, 29)
    start_day = anchor - dt.timedelta(days=364)

    with Session(engine) as session:
        session.add(
            SchemaMigration(
                version=SCHEMA_VERSION, name="multi_user_profiles", applied_utc=1760000000
            )
        )
        session.add(
            User(
                user_id=1,
                slug="default",
                display_name="Default",
                timezone="Asia/Tokyo",
                unit_system="metric",
                merge_strategy="max",
                is_default=1,
                created_utc=1760000000,
                updated_utc=1760000000,
            )
        )
        session.add(
            Device(
                device_mac=MAC,
                name="HK13_XXXX",
                firmware_rev="HK13_1.00.10_260902",
                hardware_rev="HK13_V1.0",
                first_seen_utc=1760000000,
                last_seen_utc=1795880000,
            )
        )
        session.add(
            DeviceAssignment(
                device_mac=MAC,
                user_id=1,
                priority=100,
                assigned_at_utc=1760000000,
                is_active=1,
            )
        )
        session.add(
            DeviceConfig(
                device_mac=MAC,
                config_key="hr_continuous",
                config_json='{"enabled": true, "interval_min": 10}',
                updated_utc=1795880000,
            )
        )
        run = SyncRun(
            device_mac=MAC,
            user_id=1,
            started_utc=1795879900,
            finished_utc=1795880000,
            status="completed",
            tz_offset_min=540,
            lookback_days=7,
        )
        session.add(run)
        session.flush()
        session.add(
            SyncDomainLog(
                run_id=run.run_id,
                domain="hr_5m",
                fetched_raw=288,
                valid_records=288,
                skipped_invalid=0,
                inserted=288,
                updated=0,
                unchanged=0,
                status="ok",
            )
        )

        hr_batch: list[dict[str, object]] = []
        act_batch: list[dict[str, object]] = []
        dsum_batch: list[dict[str, object]] = []
        spo2_batch: list[dict[str, object]] = []
        stress_batch: list[dict[str, object]] = []
        hrv_batch: list[dict[str, object]] = []
        energy_batch: list[dict[str, object]] = []
        battery_batch: list[dict[str, object]] = []

        for day_i in range(365):
            d = start_day + dt.timedelta(days=day_i)
            d_str = d.isoformat()
            base_utc = int(dt.datetime(d.year, d.month, d.day, tzinfo=dt.UTC).timestamp()) - 32400
            is_weekend = d.weekday() >= 5
            trend_shift = -3.0 * (day_i / 365.0)  # improving RHR over the year

            # Day 360: inject recovery strain anomaly + SpO2 dip
            anomaly = day_i == 360

            rhr_target = 61.0 + trend_shift + (10.0 if anomaly else 0.0)
            hrv_target = 48.0 - trend_shift * 2.0 + (-18.0 if anomaly else 0.0)
            steps_target = (9800 if is_weekend else 7800) + int(400 * math.sin(day_i / 7.0))

            for slot in range(288):
                is_night = slot < 84
                bpm = int(
                    round(rhr_target if is_night else rhr_target + 16 + 8 * math.sin(slot / 24.0))
                )
                hr_batch.append(
                    {
                        "user_id": 1,
                        "source_device_mac": MAC,
                        "local_date": d_str,
                        "slot_index": slot,
                        "bucket_ts_utc": base_utc + slot * 300,
                        "tz_offset_min": 540,
                        "bpm": max(42, min(180, bpm)),
                        "first_sync_run_id": run.run_id,
                        "last_sync_run_id": run.run_id,
                    }
                )
                # Energy score: recharge at night, drain in day
                if slot < 84:
                    score = min(98, 45 + int(slot * 0.6))
                else:
                    score = max(18, 95 - int((slot - 84) * 0.3))
                energy_batch.append(
                    {
                        "user_id": 1,
                        "local_date": d_str,
                        "slot_index": slot,
                        "score": score,
                        "delta": 0.5 if slot < 84 else -0.3,
                        "driver": "sleep" if slot < 84 else "activity",
                        "computed_utc": 1795880000,
                    }
                )

            per_slot_steps = steps_target // 32
            for slot in range(32, 64):
                act_batch.append(
                    {
                        "user_id": 1,
                        "source_device_mac": MAC,
                        "local_date": d_str,
                        "slot_index": slot,
                        "bucket_ts_utc": base_utc + slot * 900,
                        "tz_offset_min": 540,
                        "steps": per_slot_steps,
                        "calories": per_slot_steps // 20,
                        "distance_m": int(per_slot_steps * 0.72),
                        "first_sync_run_id": run.run_id,
                        "last_sync_run_id": run.run_id,
                    }
                )
            dsum_batch.append(
                {
                    "user_id": 1,
                    "source_device_mac": MAC,
                    "local_date": d_str,
                    "total_steps": steps_target,
                    "running_steps": steps_target // 10,
                    "calories": steps_target // 20,
                    "distance_m": int(steps_target * 0.72),
                    "active_seconds": 3600,
                    "updated_utc": 1795880000,
                    "last_sync_run_id": run.run_id,
                }
            )

            for hr_idx in range(24):
                min_o2 = 93 if (anomaly and hr_idx == 3) else 97
                spo2_batch.append(
                    {
                        "user_id": 1,
                        "source_device_mac": MAC,
                        "local_date": d_str,
                        "hour_index": hr_idx,
                        "bucket_ts_utc": base_utc + hr_idx * 3600,
                        "tz_offset_min": 540,
                        "min_spo2": min_o2,
                        "max_spo2": 99,
                        "first_sync_run_id": run.run_id,
                        "last_sync_run_id": run.run_id,
                    }
                )

            for slot in range(48):
                s_val = int(
                    22 if slot < 14 else (34 if is_weekend else 44) + (18 if anomaly else 0)
                )
                stress_batch.append(
                    {
                        "user_id": 1,
                        "source_device_mac": MAC,
                        "local_date": d_str,
                        "slot_index": slot,
                        "bucket_ts_utc": base_utc + slot * 1800,
                        "tz_offset_min": 540,
                        "stress_value": max(10, min(95, s_val)),
                        "first_sync_run_id": run.run_id,
                        "last_sync_run_id": run.run_id,
                    }
                )
                hrv_batch.append(
                    {
                        "user_id": 1,
                        "source_device_mac": MAC,
                        "local_date": d_str,
                        "slot_index": slot,
                        "bucket_ts_utc": base_utc + slot * 1800,
                        "tz_offset_min": 540,
                        "hrv_ms": max(15, min(120, int(round(hrv_target)))),
                        "first_sync_run_id": run.run_id,
                        "last_sync_run_id": run.run_id,
                    }
                )

            if day_i >= 335:
                battery_batch.append(
                    {
                        "device_mac": MAC,
                        "recorded_ts_utc": base_utc + 43200,
                        "level_pct": 100 - ((day_i * 7) % 85),
                        "is_charging": 1 if day_i % 10 == 0 else 0,
                        "source": "poll",
                    }
                )

            sleep_total = 480 if is_weekend else 430
            sleep_start = base_utc - (1800 if not is_weekend else -1800)
            sleep_sess = SleepSession(
                user_id=1,
                source_device_mac=MAC,
                local_date=d_str,
                is_nap=0,
                start_ts_utc=sleep_start,
                end_ts_utc=sleep_start + sleep_total * 60,
                tz_offset_min=540,
                total_min=sleep_total,
                deep_min=100,
                light_min=sleep_total - 210,
                rem_min=90,
                awake_min=20,
                protocol_version="bigdata_0x27",
                segments_sha256=f"hash_{day_i}",
                first_sync_run_id=run.run_id,
                last_sync_run_id=run.run_id,
            )
            session.add(sleep_sess)
            if day_i == 364:
                session.flush()
                session.add_all(
                    [
                        SleepSegment(
                            session_id=sleep_sess.session_id,
                            seq_index=0,
                            stage="light",
                            raw_stage_code=1,
                            start_ts_utc=sleep_start,
                            duration_min=60,
                        ),
                        SleepSegment(
                            session_id=sleep_sess.session_id,
                            seq_index=1,
                            stage="deep",
                            raw_stage_code=2,
                            start_ts_utc=sleep_start + 3600,
                            duration_min=100,
                        ),
                        SleepSegment(
                            session_id=sleep_sess.session_id,
                            seq_index=2,
                            stage="rem",
                            raw_stage_code=4,
                            start_ts_utc=sleep_start + 9600,
                            duration_min=90,
                        ),
                    ]
                )

        session.bulk_insert_mappings(HeartRate5m.__mapper__, hr_batch)
        session.bulk_insert_mappings(EnergyScore5m.__mapper__, energy_batch)
        session.bulk_insert_mappings(Activity15m.__mapper__, act_batch)
        session.bulk_insert_mappings(DailyActivitySummary.__mapper__, dsum_batch)
        session.bulk_insert_mappings(SpO2Hourly.__mapper__, spo2_batch)
        session.bulk_insert_mappings(Stress30m.__mapper__, stress_batch)
        session.bulk_insert_mappings(HRV30m.__mapper__, hrv_batch)
        session.bulk_insert_mappings(BatteryReading.__mapper__, battery_batch)
        session.add(
            DeviceAlert(
                device_mac=MAC,
                alert_type="high_hr",
                triggered_ts_utc=1795870000,
                value=165.0,
                message="Heart rate exceeded 160 bpm",
            )
        )
        session.commit()

    engine.dispose()
    return db_file


@pytest.fixture()
def year_client(synthetic_year_db: Path) -> TestClient:
    app = create_app(VizSettings(db_url=f"sqlite:///{synthetic_year_db}"))
    return TestClient(app)


@pytest.fixture()
def empty_client(tmp_path: Path) -> TestClient:
    db_file = tmp_path / "empty.db"
    app = create_app(VizSettings(db_url=f"sqlite:///{db_file}"), ensure_schema=True)
    return TestClient(app)
