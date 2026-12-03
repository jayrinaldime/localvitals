"""Tests for v1->v2 ORM migration, watch handoff isolation, multi-watch merging, and cascade delete."""

from __future__ import annotations

import sqlite3
from pathlib import Path

import pytest

from core.db.connection import build_engine, build_readonly_engine
from core.db.migrations import SchemaVersionError, migrate_v1_to_v2
from core.db.models import DailyNote, SyncRun
from core.db.repository import WatchRepository
from core.db.verifier import verify_database
from core.queries.intraday import query_today_dashboard
from core.queries.rollups import query_daily_rollups
from core.schemas import (
    Activity15mDTO,
    HeartRate5mDTO,
    SleepSegmentDTO,
    SleepSessionDTO,
    SpO2HourlyDTO,
)

MAC_A = "AA:BB:CC:DD:EE:01"
MAC_B = "AA:BB:CC:DD:EE:02"


def _seed_legacy_v1_db(db_path: Path) -> None:
    """Create a populated legacy v1 single-user SQLite database."""
    with sqlite3.connect(str(db_path)) as conn:
        conn.executescript("""
            CREATE TABLE devices (
                device_mac VARCHAR(32) PRIMARY KEY,
                name VARCHAR(128),
                os_ble_address VARCHAR(64),
                firmware_rev VARCHAR(128),
                hardware_rev VARCHAR(128),
                cap_primary_hex VARCHAR(64),
                cap_extended_hex VARCHAR(64),
                capabilities_json TEXT,
                first_seen_utc INTEGER NOT NULL,
                last_seen_utc INTEGER NOT NULL
            );
            CREATE TABLE device_configs (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                config_key VARCHAR(64) NOT NULL,
                config_json TEXT NOT NULL,
                raw_hex VARCHAR(64),
                updated_utc INTEGER NOT NULL,
                PRIMARY KEY (device_mac, config_key)
            );
            CREATE TABLE desired_device_configs (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                config_key VARCHAR(64) NOT NULL,
                config_json TEXT NOT NULL,
                updated_utc INTEGER NOT NULL,
                applied_utc INTEGER,
                PRIMARY KEY (device_mac, config_key)
            );
            CREATE TABLE sync_runs (
                run_id INTEGER PRIMARY KEY AUTOINCREMENT,
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                started_utc INTEGER NOT NULL,
                finished_utc INTEGER,
                status VARCHAR(16) NOT NULL,
                tz_offset_min INTEGER NOT NULL,
                lookback_days INTEGER NOT NULL,
                error_message TEXT
            );
            CREATE TABLE sync_domain_logs (
                run_id INTEGER NOT NULL REFERENCES sync_runs(run_id) ON DELETE CASCADE,
                domain VARCHAR(32) NOT NULL,
                fetched_raw INTEGER NOT NULL,
                valid_records INTEGER NOT NULL,
                skipped_invalid INTEGER NOT NULL,
                inserted INTEGER NOT NULL,
                updated INTEGER NOT NULL,
                unchanged INTEGER NOT NULL,
                payload_sha256 VARCHAR(64),
                status VARCHAR(16) NOT NULL,
                error_message TEXT,
                PRIMARY KEY (run_id, domain)
            );
            CREATE TABLE raw_sync_payloads (
                payload_id INTEGER PRIMARY KEY AUTOINCREMENT,
                run_id INTEGER NOT NULL REFERENCES sync_runs(run_id) ON DELETE CASCADE,
                domain VARCHAR(32) NOT NULL,
                day_offset INTEGER,
                cmd_hex VARCHAR(16) NOT NULL,
                raw_hex TEXT NOT NULL,
                sha256 VARCHAR(64) NOT NULL
            );
            CREATE TABLE heart_rate_5m (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                local_date VARCHAR(10) NOT NULL,
                slot_index INTEGER NOT NULL,
                bucket_ts_utc INTEGER NOT NULL,
                tz_offset_min INTEGER NOT NULL,
                bpm INTEGER NOT NULL,
                first_sync_run_id INTEGER,
                last_sync_run_id INTEGER,
                PRIMARY KEY (device_mac, local_date, slot_index)
            );
            CREATE TABLE activity_15m (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                local_date VARCHAR(10) NOT NULL,
                slot_index INTEGER NOT NULL,
                bucket_ts_utc INTEGER NOT NULL,
                tz_offset_min INTEGER NOT NULL,
                steps INTEGER NOT NULL,
                calories INTEGER NOT NULL,
                distance_m INTEGER NOT NULL,
                first_sync_run_id INTEGER,
                last_sync_run_id INTEGER,
                PRIMARY KEY (device_mac, local_date, slot_index)
            );
            CREATE TABLE daily_activity_summary (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                local_date VARCHAR(10) NOT NULL,
                total_steps INTEGER NOT NULL,
                running_steps INTEGER NOT NULL,
                calories INTEGER NOT NULL,
                distance_m INTEGER NOT NULL,
                active_seconds INTEGER NOT NULL,
                updated_utc INTEGER NOT NULL,
                last_sync_run_id INTEGER,
                PRIMARY KEY (device_mac, local_date)
            );
            CREATE TABLE spo2_hourly (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                local_date VARCHAR(10) NOT NULL,
                hour_index INTEGER NOT NULL,
                bucket_ts_utc INTEGER NOT NULL,
                tz_offset_min INTEGER NOT NULL,
                min_spo2 INTEGER NOT NULL,
                max_spo2 INTEGER NOT NULL,
                first_sync_run_id INTEGER,
                last_sync_run_id INTEGER,
                PRIMARY KEY (device_mac, local_date, hour_index)
            );
            CREATE TABLE stress_30m (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                local_date VARCHAR(10) NOT NULL,
                slot_index INTEGER NOT NULL,
                bucket_ts_utc INTEGER NOT NULL,
                tz_offset_min INTEGER NOT NULL,
                stress_value INTEGER NOT NULL,
                first_sync_run_id INTEGER,
                last_sync_run_id INTEGER,
                PRIMARY KEY (device_mac, local_date, slot_index)
            );
            CREATE TABLE hrv_30m (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                local_date VARCHAR(10) NOT NULL,
                slot_index INTEGER NOT NULL,
                bucket_ts_utc INTEGER NOT NULL,
                tz_offset_min INTEGER NOT NULL,
                hrv_ms INTEGER NOT NULL,
                first_sync_run_id INTEGER,
                last_sync_run_id INTEGER,
                PRIMARY KEY (device_mac, local_date, slot_index)
            );
            CREATE TABLE sleep_sessions (
                session_id INTEGER PRIMARY KEY AUTOINCREMENT,
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                local_date VARCHAR(10) NOT NULL,
                is_nap INTEGER NOT NULL,
                start_ts_utc INTEGER NOT NULL,
                end_ts_utc INTEGER NOT NULL,
                tz_offset_min INTEGER NOT NULL,
                total_min INTEGER NOT NULL,
                deep_min INTEGER NOT NULL,
                light_min INTEGER NOT NULL,
                rem_min INTEGER NOT NULL,
                awake_min INTEGER NOT NULL,
                protocol_version VARCHAR(32) NOT NULL,
                segments_sha256 VARCHAR(64) NOT NULL,
                first_sync_run_id INTEGER,
                last_sync_run_id INTEGER
            );
            CREATE TABLE sleep_segments (
                session_id INTEGER NOT NULL REFERENCES sleep_sessions(session_id) ON DELETE CASCADE,
                seq_index INTEGER NOT NULL,
                stage VARCHAR(16) NOT NULL,
                raw_stage_code INTEGER NOT NULL,
                start_ts_utc INTEGER NOT NULL,
                duration_min INTEGER NOT NULL,
                PRIMARY KEY (session_id, seq_index)
            );
            CREATE TABLE point_measurements (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                metric_type VARCHAR(16) NOT NULL,
                measured_ts_utc INTEGER NOT NULL,
                source VARCHAR(24) NOT NULL,
                tz_offset_min INTEGER NOT NULL,
                value FLOAT NOT NULL,
                sync_run_id INTEGER,
                PRIMARY KEY (device_mac, metric_type, measured_ts_utc, source)
            );
            CREATE TABLE battery_readings (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                recorded_ts_utc INTEGER NOT NULL,
                level_pct INTEGER NOT NULL,
                is_charging INTEGER NOT NULL,
                source VARCHAR(16) NOT NULL,
                PRIMARY KEY (device_mac, recorded_ts_utc)
            );
            CREATE TABLE device_alerts (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                alert_type VARCHAR(32) NOT NULL,
                triggered_ts_utc INTEGER NOT NULL,
                value FLOAT,
                message TEXT NOT NULL,
                PRIMARY KEY (device_mac, alert_type, triggered_ts_utc)
            );
            CREATE TABLE energy_scores_5m (
                device_mac VARCHAR(32) NOT NULL REFERENCES devices(device_mac) ON DELETE CASCADE,
                local_date VARCHAR(10) NOT NULL,
                slot_index INTEGER NOT NULL,
                score INTEGER NOT NULL,
                delta FLOAT NOT NULL,
                driver VARCHAR(64) NOT NULL,
                computed_utc INTEGER NOT NULL,
                PRIMARY KEY (device_mac, local_date, slot_index)
            );
            CREATE TABLE daily_notes (
                local_date VARCHAR(10) PRIMARY KEY,
                actual_sleep_start VARCHAR(5),
                actual_sleep_end VARCHAR(5),
                actual_sleep_quality INTEGER,
                nap_windows_json TEXT,
                tags_json TEXT,
                notes TEXT NOT NULL DEFAULT '',
                created_utc INTEGER NOT NULL,
                updated_utc INTEGER NOT NULL
            );
            """)
        conn.execute(
            "INSERT INTO devices (device_mac, name, first_seen_utc, last_seen_utc) VALUES (?, 'HK13_XXXX', 1764000000, 1764100000)",
            (MAC_A,),
        )
        conn.execute(
            "INSERT INTO sync_runs (run_id, device_mac, started_utc, finished_utc, status, tz_offset_min, lookback_days) VALUES (5, ?, 1764100000, 1764100010, 'completed', 540, 2)",
            (MAC_A,),
        )
        conn.execute(
            "INSERT INTO sync_domain_logs VALUES (5, 'hr_5m', 2, 2, 0, 2, 0, 0, 'sha', 'completed', NULL)"
        )
        conn.execute(
            "INSERT INTO heart_rate_5m VALUES (?, '2026-11-28', 10, 1764288000, 540, 68, 5, 5)",
            (MAC_A,),
        )
        conn.execute(
            "INSERT INTO sleep_sessions VALUES (42, ?, '2026-11-28', 0, 1764280000, 1764300000, 540, 333, 100, 180, 53, 0, 'bigdata_0x27', 'hash42', 5, 5)",
            (MAC_A,),
        )
        conn.execute("INSERT INTO sleep_segments VALUES (42, 0, 'deep', 1, 1764280000, 100)")
        conn.execute("INSERT INTO sleep_segments VALUES (42, 1, 'light', 2, 1764286000, 180)")
        conn.execute(
            "INSERT INTO energy_scores_5m VALUES (?, '2026-11-28', 10, 82, 0.1, 'rest_recovery', 1764100010)",
            (MAC_A,),
        )
        conn.execute(
            "INSERT INTO daily_notes VALUES ('2026-11-28', '23:15', '07:00', 4, NULL, '[\"gym\"]', 'Felt great', 1764100000, 1764100000)"
        )
        conn.commit()


def test_v1_schema_guard_and_orm_migration(tmp_path: Path) -> None:
    db_file = tmp_path / "legacy.db"
    _seed_legacy_v1_db(db_file)

    # 1. Fail-fast startup guard rejects unmigrated v1 DB
    with pytest.raises(SchemaVersionError):
        build_engine(db_path=db_file)
    with pytest.raises(SchemaVersionError):
        build_readonly_engine(db_path=db_file)

    # 2. Dry-run succeeds and leaves source DB untouched (still v1)
    dry = migrate_v1_to_v2(
        db_file,
        default_user_name="Alex",
        default_user_slug="alex",
        timezone="Asia/Tokyo",
        dry_run=True,
    )
    assert dry.dry_run is True
    assert dry.already_v2 is False
    assert dry.integrity_ok is True
    assert dry.fk_violations == 0
    assert dry.orphan_sleep_segments == 0
    assert dry.before_counts == dry.after_counts
    with pytest.raises(SchemaVersionError):
        build_engine(db_path=db_file)

    # 3. Live migration creates backup, upgrades to v2, preserves all rows & sleep_segments
    res = migrate_v1_to_v2(
        db_file,
        default_user_name="Alex",
        default_user_slug="alex",
        timezone="Asia/Tokyo",
        dry_run=False,
    )
    assert res.already_v2 is False
    assert res.backup_path is not None and Path(res.backup_path).is_file()
    assert res.devices_assigned == 1
    assert res.before_counts == res.after_counts

    # 4. Idempotent second migration call is a clean no-op
    res2 = migrate_v1_to_v2(db_file, dry_run=False)
    assert res2.already_v2 is True

    # 5. Upgraded DB passes full verifier and queries under user_id=1
    repo = WatchRepository.from_config(db_path=db_file)
    report = verify_database(repo)
    assert report.passed is True
    user = repo.get_default_user()
    assert user is not None and user.slug == "alex" and user.timezone == "Asia/Tokyo"
    assert len(repo.read_table_df("heart_rate_5m", user_id=1)) == 1
    assert len(repo.read_table_df("sleep_segments")) == 2
    assert len(repo.read_table_df("daily_notes", user_id=1)) == 1


def test_watch_unlink_preserves_history_and_handoff_isolates_profiles(tmp_path: Path) -> None:
    repo = WatchRepository.from_config(db_path=tmp_path / "handoff.db")
    user_a = repo.create_user("Alex", "alex")
    user_b = repo.create_user("Sam", "sam")

    # Assign watch to Alex, store HR + desired config
    repo.assign_device(MAC_A, user_a.user_id, device_name="HK13_XXXX")
    repo.upsert_desired_device_config(MAC_A, "hr_continuous", {"enabled": True, "interval_min": 5})
    repo.upsert_heart_rate_5m(
        [
            HeartRate5mDTO(
                device_mac=MAC_A,
                local_date="2026-12-01",
                slot_index=20,
                bucket_ts_utc=1_764_550_000,
                tz_offset_min=540,
                bpm=64,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=user_a.user_id,
    )

    # Cannot assign to Sam while still active on Alex
    with pytest.raises(ValueError, match="currently assigned"):
        repo.assign_device(MAC_A, user_b.user_id)

    # Unlink from Alex: desired configs cleared, zero health rows deleted
    assert repo.unassign_device(MAC_A, user_a.user_id) is True
    assert repo.get_desired_device_configs(MAC_A) == {}
    assert len(repo.read_table_df("heart_rate_5m", user_id=user_a.user_id)) == 1

    # Reassign SAME watch to Sam on the SAME day -> zero mixing
    repo.assign_device(MAC_A, user_b.user_id)
    repo.upsert_heart_rate_5m(
        [
            HeartRate5mDTO(
                device_mac=MAC_A,
                local_date="2026-12-01",
                slot_index=20,
                bucket_ts_utc=1_764_550_000,
                tz_offset_min=540,
                bpm=88,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=user_b.user_id,
    )

    with repo.session() as sess:
        dash_a = query_today_dashboard(sess, "2026-12-01", user_id=user_a.user_id)
        dash_b = query_today_dashboard(sess, "2026-12-01", user_id=user_b.user_id)
        assert [p.bpm for p in dash_a.heart_rate] == [64]
        assert [p.bpm for p in dash_b.heart_rate] == [88]


def test_concurrent_multi_watch_merge_strategies(tmp_path: Path) -> None:
    repo = WatchRepository.from_config(db_path=tmp_path / "multiwatch.db")
    user = repo.create_user("Alex", "alex", merge_strategy="max")
    repo.assign_device(MAC_A, user.user_id, priority=10, device_name="Primary Watch")
    repo.assign_device(MAC_B, user.user_id, priority=20, device_name="Sleep Band")

    # Both watches record the SAME 15m activity slot & 5m HR slot & SpO2 hour & overlapping sleep
    repo.upsert_activity_15m(
        [
            Activity15mDTO(
                device_mac=MAC_A,
                local_date="2026-12-02",
                slot_index=40,
                bucket_ts_utc=1_764_640_000,
                tz_offset_min=0,
                steps=500,
                calories=25,
                distance_m=380,
            ),
            Activity15mDTO(
                device_mac=MAC_B,
                local_date="2026-12-02",
                slot_index=40,
                bucket_ts_utc=1_764_640_000,
                tz_offset_min=0,
                steps=620,
                calories=30,
                distance_m=450,
            ),
        ],
        fetched_raw=2,
        skipped_invalid=0,
        user_id=user.user_id,
    )
    repo.upsert_heart_rate_5m(
        [
            HeartRate5mDTO(
                device_mac=MAC_A,
                local_date="2026-12-02",
                slot_index=10,
                bucket_ts_utc=1_764_636_000,
                tz_offset_min=0,
                bpm=60,
            ),
            HeartRate5mDTO(
                device_mac=MAC_B,
                local_date="2026-12-02",
                slot_index=10,
                bucket_ts_utc=1_764_636_000,
                tz_offset_min=0,
                bpm=70,
            ),
        ],
        fetched_raw=2,
        skipped_invalid=0,
        user_id=user.user_id,
    )
    repo.upsert_spo2_hourly(
        [
            SpO2HourlyDTO(
                device_mac=MAC_A,
                local_date="2026-12-02",
                hour_index=3,
                bucket_ts_utc=1_764_644_400,
                tz_offset_min=0,
                min_spo2=94,
                max_spo2=98,
            ),
            SpO2HourlyDTO(
                device_mac=MAC_B,
                local_date="2026-12-02",
                hour_index=3,
                bucket_ts_utc=1_764_644_400,
                tz_offset_min=0,
                min_spo2=96,
                max_spo2=99,
            ),
        ],
        fetched_raw=2,
        skipped_invalid=0,
        user_id=user.user_id,
    )
    repo.upsert_sleep_sessions(
        [
            SleepSessionDTO(
                device_mac=MAC_A,
                local_date="2026-12-02",
                is_nap=False,
                start_ts_utc=1_764_633_600,
                end_ts_utc=1_764_655_200,
                tz_offset_min=0,
                total_min=360,
                deep_min=100,
                light_min=200,
                rem_min=60,
                awake_min=0,
                protocol_version="bigdata_0x27",
                segments_sha256="a" * 64,
                segments=[
                    SleepSegmentDTO(
                        seq_index=0,
                        stage="deep",
                        raw_stage_code=1,
                        start_ts_utc=1_764_633_600,
                        duration_min=360,
                    )
                ],
            ),
            SleepSessionDTO(
                device_mac=MAC_B,
                local_date="2026-12-02",
                is_nap=False,
                start_ts_utc=1_764_634_200,
                end_ts_utc=1_764_659_400,
                tz_offset_min=0,
                total_min=420,
                deep_min=120,
                light_min=240,
                rem_min=60,
                awake_min=0,
                protocol_version="bigdata_0x27",
                segments_sha256="b" * 64,
                segments=[
                    SleepSegmentDTO(
                        seq_index=0,
                        stage="deep",
                        raw_stage_code=1,
                        start_ts_utc=1_764_634_200,
                        duration_min=420,
                    )
                ],
            ),
        ],
        fetched_raw=2,
        skipped_invalid=0,
        user_id=user.user_id,
    )

    # Default strategy='max': steps=620 (NOT 1120!), HR=70, SpO2=96..99, Sleep=420m
    with repo.session() as sess:
        dash = query_today_dashboard(sess, "2026-12-02", user_id=user.user_id)
        assert [a.steps for a in dash.activity] == [620]
        assert [h.bpm for h in dash.heart_rate] == [70]
        assert [(o.min_spo2, o.max_spo2) for o in dash.spo2] == [(96, 99)]
        assert len(dash.sleep_sessions) == 1 and dash.sleep_sessions[0].total_min == 420
        rollups = query_daily_rollups(sess, user.user_id, "2026-12-02", "2026-12-02")
        assert rollups[0].steps == 620
        assert rollups[0].sleep_total_min == 420

    # Switch to strategy='priority' -> MAC_A (priority 10) wins over MAC_B (priority 20)
    repo.update_user(user.user_id, merge_strategy="priority")
    with repo.session() as sess:
        dash_p = query_today_dashboard(sess, "2026-12-02", user_id=user.user_id)
        assert [a.steps for a in dash_p.activity] == [500]
        assert [h.bpm for h in dash_p.heart_rate] == [60]
        assert dash_p.sleep_sessions[0].total_min == 360

    # Switch to strategy='average' -> average of 500 & 620 = 560, HR = 65
    repo.update_user(user.user_id, merge_strategy="average")
    with repo.session() as sess:
        dash_avg = query_today_dashboard(sess, "2026-12-02", user_id=user.user_id)
        assert [a.steps for a in dash_avg.activity] == [560]
        assert [h.bpm for h in dash_avg.heart_rate] == [65]


def test_permanent_profile_delete_cascades_and_promotes_default(tmp_path: Path) -> None:
    repo = WatchRepository.from_config(db_path=tmp_path / "delete_user.db")
    u1 = repo.create_user("Alex", "alex")
    u2 = repo.create_user("Sam", "sam")
    assert u1.is_default == 1 and u2.is_default == 0

    repo.update_user(u1.user_id, avatar_path="avatars/user_1.webp", avatar_updated_utc=123)
    repo.assign_device(MAC_A, u1.user_id)
    run_id = repo.start_sync_run(MAC_A, 0, 1, user_id=u1.user_id)
    repo.upsert_heart_rate_5m(
        [
            HeartRate5mDTO(
                device_mac=MAC_A,
                local_date="2026-12-02",
                slot_index=5,
                bucket_ts_utc=1_764_636_000,
                tz_offset_min=0,
                bpm=65,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=u1.user_id,
    )
    with repo.session() as sess, sess.begin():
        sess.add(
            DailyNote(
                user_id=u1.user_id,
                local_date="2026-12-02",
                notes="Alex note",
                created_utc=100,
                updated_utc=100,
            )
        )

    deleted, avatar_path = repo.delete_user(u1.user_id)
    assert deleted is True
    assert avatar_path == "avatars/user_1.webp"

    # Sam is automatically promoted to default
    u2_after = repo.get_user(u2.user_id)
    assert u2_after is not None and u2_after.is_default == 1

    # All Alex health data, notes, and assignments cascaded away; device & sync_run preserved
    assert len(repo.read_table_df("heart_rate_5m")) == 0
    assert len(repo.read_table_df("daily_notes")) == 0
    assert repo.get_active_assignment(MAC_A) is None
    assert repo.get_device(MAC_A) is not None
    with repo.session() as sess:
        run = sess.get(SyncRun, run_id)
        assert run is not None and run.user_id is None
    assert verify_database(repo).passed is True
