"""Tests for v003_ble_scale migration, source-aware storage, and range analytics."""

from __future__ import annotations

import datetime as dt
from pathlib import Path

from sqlalchemy import create_engine, inspect, text

from core.ble.scales.base import (
    ScaleDeviceInfo,
    ScaleRecord,
    ScaleSyncResult,
)
from core.db.connection import build_app_write_engine, build_readonly_engine, build_session_factory
from core.db.migrations import get_schema_version, migrate_v2_to_v3
from core.db.models import BodyCompositionDetail
from core.db.repository import WatchRepository, compute_profile_sync_hash
from core.queries.body import query_body_metrics_summary
from core.queries.report import build_health_report

DUMMY_SCALE_MAC = "AA:BB:CC:DD:EE:FF"


def test_v003_migration_idempotent_and_preserves_v2_data(tmp_path: Path) -> None:
    db_path = tmp_path / "legacy_v2.db"
    engine = create_engine(f"sqlite:///{db_path}", future=True)
    with engine.begin() as conn:
        conn.execute(
            text(
                "CREATE TABLE schema_migrations ("
                "version INTEGER PRIMARY KEY, name VARCHAR(128) NOT NULL, "
                "applied_utc INTEGER NOT NULL, checksum VARCHAR(128))"
            )
        )
        conn.execute(
            text(
                "INSERT INTO schema_migrations VALUES (2, 'multi_user_profiles', 1764000000, NULL)"
            )
        )
        conn.execute(
            text(
                "CREATE TABLE users ("
                "user_id INTEGER PRIMARY KEY AUTOINCREMENT, slug VARCHAR(64) UNIQUE NOT NULL, "
                "display_name VARCHAR(128) NOT NULL, timezone VARCHAR(64) NOT NULL DEFAULT 'UTC', "
                "unit_system VARCHAR(16) NOT NULL DEFAULT 'metric', "
                "merge_strategy VARCHAR(24) NOT NULL DEFAULT 'max', "
                "birth_year INTEGER, sex VARCHAR(16), height_cm FLOAT, "
                "avatar_path VARCHAR(256), avatar_updated_utc INTEGER, "
                "is_default INTEGER NOT NULL DEFAULT 0, "
                "created_utc INTEGER NOT NULL, updated_utc INTEGER NOT NULL)"
            )
        )
        conn.execute(
            text(
                "INSERT INTO users (slug, display_name, is_default, created_utc, updated_utc) "
                "VALUES ('default', 'Default User', 1, 1764000000, 1764000000)"
            )
        )
        conn.execute(
            text(
                "CREATE TABLE devices ("
                "device_mac VARCHAR(32) PRIMARY KEY, name VARCHAR(128), "
                "os_ble_address VARCHAR(64), firmware_rev VARCHAR(128), "
                "hardware_rev VARCHAR(128), cap_primary_hex VARCHAR(64), "
                "cap_extended_hex VARCHAR(64), capabilities_json TEXT, "
                "is_archived INTEGER NOT NULL DEFAULT 0, "
                "first_seen_utc INTEGER NOT NULL, last_seen_utc INTEGER NOT NULL)"
            )
        )
        conn.execute(
            text(
                "CREATE TABLE body_weight_logs ("
                "log_id INTEGER PRIMARY KEY AUTOINCREMENT, user_id INTEGER NOT NULL, "
                "client_uuid VARCHAR(36), local_date VARCHAR(10) NOT NULL, "
                "measured_ts_utc INTEGER NOT NULL, weight_kg FLOAT NOT NULL, "
                "body_fat_pct FLOAT, source VARCHAR(24) NOT NULL DEFAULT 'manual', "
                "notes TEXT NOT NULL DEFAULT '', created_utc INTEGER NOT NULL, "
                "updated_utc INTEGER NOT NULL, deleted_utc INTEGER)"
            )
        )
        conn.execute(
            text(
                "INSERT INTO body_weight_logs "
                "(user_id, client_uuid, local_date, measured_ts_utc, weight_kg, "
                "source, notes, created_utc, updated_utc) "
                "VALUES (1, 'uuid-1', '2026-11-01', 1761955200, 74.2, "
                "'manual', 'existing', 1761955200, 1761955200)"
            )
        )

    assert get_schema_version(engine) == 2
    migrate_v2_to_v3(engine)
    assert get_schema_version(engine) == 3
    # Idempotent re-run
    migrate_v2_to_v3(engine)
    assert get_schema_version(engine) == 3

    insp = inspect(engine)
    tables = set(insp.get_table_names())
    assert "body_composition_details" in tables
    assert "scale_slot_mappings" in tables
    assert "scale_sync_settings" in tables
    assert "birth_date" in {c["name"] for c in insp.get_columns("users")}
    assert "device_type" in {c["name"] for c in insp.get_columns("devices")}

    with engine.connect() as conn:
        row = conn.execute(
            text("SELECT weight_kg, notes FROM body_weight_logs WHERE log_id = 1")
        ).first()
        assert row is not None
        assert row[0] == 74.2
        assert row[1] == "existing"
        mig = conn.execute(
            text("SELECT COUNT(*) FROM schema_migrations WHERE version = 3")
        ).scalar()
        assert mig == 1


def test_ring_buffer_dedup_watermark_and_source_aware_storage(tmp_path: Path) -> None:
    db_path = tmp_path / "scale.db"
    rw_engine = build_app_write_engine(db_path=db_path)
    repo = WatchRepository(rw_engine)
    user = repo.create_user(
        "Athlete",
        "athlete",
        timezone="UTC",
        birth_date="1995-05-12",
        sex="male",
        height_cm=175.0,
    )
    assert user.birth_year == 1995
    assert compute_profile_sync_hash("1995-05-12", "male", 175.0) == compute_profile_sync_hash(
        "1995-05-12", "male", 175.0
    )

    repo.register_scale_device(DUMMY_SCALE_MAC, name="BLESmart_0001")
    repo.assign_device("11:22:33:44:55:66", user.user_id, label="Test Watch")
    base_ts = 1_764_547_200  # 2025-12-01 00:00:00 UTC
    # Set watermark to skip the very first record (index 0)
    repo.upsert_scale_slot_mapping(
        DUMMY_SCALE_MAC, 1, user_id=user.user_id, ignore_before_utc=base_ts + 3600
    )

    records: list[ScaleRecord] = []
    for i in range(30):
        ts = base_ts + i * 86400
        records.append(
            ScaleRecord(
                slot_index=1,
                measured_ts_utc=ts,
                measured_at_iso=dt.datetime.fromtimestamp(ts, tz=dt.UTC)
                .replace(tzinfo=None)
                .isoformat(sep=" "),
                weight_kg=round(75.0 - i * 0.1, 2),
                bmi=round(24.5 - i * 0.03, 1),
                body_fat_pct=round(20.0 - i * 0.1, 1),
                skeletal_muscle_pct=round(37.0 + i * 0.05, 1),
                visceral_fat_level=7.0,
                bmr_kcal=1650,
                body_age_years=30,
                subcutaneous_fat_pct=15.0,
                raw_payload_hex="00" * 48,
            )
        )
    # Add an unmapped slot 2 record
    records.append(
        ScaleRecord(
            slot_index=2,
            measured_ts_utc=base_ts + 100,
            measured_at_iso="2025-12-01 00:01:40",
            weight_kg=60.0,
            raw_payload_hex="00" * 48,
        )
    )

    sync_res = ScaleSyncResult(
        device_mac=DUMMY_SCALE_MAC,
        driver_id="omron_krd703t_wlp",
        records=records,
        battery_pct=88,
        device_info=ScaleDeviceInfo(model_number="KRD-703T"),
    )

    first = repo.ingest_scale_sync_result(sync_res, now_utc=base_ts + 30 * 86400)
    assert first == {
        "inserted": 29,
        "skipped_unmapped": 1,
        "skipped_watermark": 1,
        "skipped_duplicate": 0,
    }

    second = repo.ingest_scale_sync_result(sync_res, now_utc=base_ts + 30 * 86400 + 60)
    assert second["inserted"] == 0
    assert second["skipped_duplicate"] == 29

    # Manual entry must strip body_fat_pct and never create BodyCompositionDetail
    manual = repo.create_body_weight_log(
        user_id=user.user_id,
        local_date="2025-12-31",
        weight_kg=71.8,
        bmi=23.4,
        body_fat_pct=19.0,  # ignored for manual
        source="manual",
        notes="morning check",
    )
    assert manual.body_fat_pct is None
    with repo.session() as sess:
        assert sess.get(BodyCompositionDetail, manual.log_id) is None

    ro_engine = build_readonly_engine(db_path=db_path)
    ro_factory = build_session_factory(ro_engine)
    with ro_factory() as sess:
        summary_30d = query_body_metrics_summary(sess, user.user_id, range_key="30d")
        assert summary_30d.latest_weight is not None
        assert summary_30d.latest_weight.source == "manual"
        assert summary_30d.latest_weight.composition is None
        assert summary_30d.latest_weight.derived is None
        assert summary_30d.weight_stats is not None
        assert summary_30d.weight_stats.count == 30
        assert summary_30d.weight_stats.min_kg == 71.8
        assert summary_30d.weight_stats.max_kg == 74.9
        assert summary_30d.period_deltas is not None
        assert summary_30d.period_deltas.weight_delta_kg == round(71.8 - 74.9, 2)

        # Check ble_scale entry has full composition + 9 derived metrics
        scale_entries = [e for e in summary_30d.weight_logs if e.source == "ble_scale"]
        assert len(scale_entries) == 29
        latest_scale = scale_entries[0]
        assert latest_scale.composition is not None
        assert latest_scale.derived is not None
        assert latest_scale.derived.fat_mass_kg is not None
        assert latest_scale.derived.ffmi is not None
        assert latest_scale.derived.muscle_to_fat_ratio is not None

        summary_1d = query_body_metrics_summary(sess, user.user_id, range_key="1d")
        assert summary_1d.period_deltas is not None
        assert summary_1d.period_deltas.weight_delta_kg == round(71.8 - 72.1, 2)

        report = build_health_report(sess, user_ref=user.user_id)
        assert report["body_metrics"] is not None
        assert report["body_metrics"]["weight_stats"]["count"] > 0


def test_backfill_omron_segmental_details(tmp_path: Path) -> None:
    from test_omron_wlp import _build_golden_48b_record

    db_path = tmp_path / "backfill.db"
    rw_engine = build_app_write_engine(db_path=db_path)
    repo = WatchRepository(rw_engine)

    user = repo.create_user("Alice", "alice", timezone="UTC")
    repo.register_scale_device(
        DUMMY_SCALE_MAC, name="Omron KRD-703T", driver_id="omron_krd703t_wlp"
    )
    repo.upsert_scale_slot_mapping(DUMMY_SCALE_MAC, 1, user_id=user.user_id)

    golden_bytes = _build_golden_48b_record()
    rec_legacy = ScaleRecord(
        slot_index=1,
        measured_ts_utc=1_796_110_215,
        measured_at_iso="2026-12-01 07:30:15",
        weight_kg=72.5,
        bmi=23.1,
        body_fat_pct=18.4,
        skeletal_muscle_pct=38.2,
        visceral_fat_level=6.5,
        bmr_kcal=1650,
        body_age_years=31,
        raw_payload_hex=golden_bytes.hex(),
    )
    sync_res = ScaleSyncResult(
        device_mac=DUMMY_SCALE_MAC,
        driver_id="omron_krd703t_wlp",
        records=[rec_legacy],
    )
    repo.ingest_scale_sync_result(sync_res, now_utc=1_796_110_300)

    updated = repo.backfill_omron_segmental_details(now_utc=1_796_110_400)
    assert updated == 1
    assert repo.backfill_omron_segmental_details(now_utc=1_796_110_500) == 0

    with repo.session() as sess:
        detail = sess.query(BodyCompositionDetail).one()
        assert detail.subcutaneous_fat_pct == 13.6
        assert detail.skeletal_muscle_arms_pct == 41.5
        assert detail.skeletal_muscle_trunk_pct == 31.4
        assert detail.skeletal_muscle_legs_pct == 52.8
        assert detail.subcutaneous_fat_arms_pct == 17.2
        assert detail.subcutaneous_fat_trunk_pct == 12.1
        assert detail.subcutaneous_fat_legs_pct == 18.0
        assert detail.ratings_json is not None
        assert '"bmi_rating": "normal"' in detail.ratings_json
        assert '"subcutaneous_fat_trunk_rating": "very_high"' in detail.ratings_json


def test_mixed_scale_and_manual_summary_preserves_scale_composition_and_trends(
    tmp_path: Path,
) -> None:
    db_path = tmp_path / "mixed_body.db"
    rw_engine = build_app_write_engine(db_path)
    migrate_v2_to_v3(rw_engine)
    repo = WatchRepository(rw_engine)

    user = repo.create_user(
        "Bob",
        "bob",
        timezone="UTC",
        unit_system="metric",
        weight_unit="lb",
        height_unit="cm",
        tape_unit="in",
        height_cm=175.0,
    )
    repo.register_scale_device(
        DUMMY_SCALE_MAC, name="Omron KRD-703T", driver_id="omron_krd703t_wlp"
    )
    repo.upsert_scale_slot_mapping(DUMMY_SCALE_MAC, 1, user_id=user.user_id)

    rec1 = ScaleRecord(
        slot_index=1,
        measured_ts_utc=1_796_000_000,
        measured_at_iso="2026-11-30 07:00:00",
        weight_kg=74.0,
        bmi=24.2,
        body_fat_pct=20.0,
        skeletal_muscle_pct=37.0,
        visceral_fat_level=7.0,
        bmr_kcal=1660,
        subcutaneous_fat_pct=14.5,
        skeletal_muscle_arms_pct=40.0,
        skeletal_muscle_trunk_pct=30.0,
        skeletal_muscle_legs_pct=51.0,
        subcutaneous_fat_arms_pct=18.0,
        subcutaneous_fat_trunk_pct=13.0,
        subcutaneous_fat_legs_pct=19.0,
        bmi_rating="normal",
        body_fat_rating="high",
        raw_payload_hex="00" * 48,
    )
    rec2 = ScaleRecord(
        slot_index=1,
        measured_ts_utc=1_796_100_000,
        measured_at_iso="2026-12-01 07:00:00",
        weight_kg=73.0,
        bmi=23.8,
        body_fat_pct=19.2,
        skeletal_muscle_pct=37.6,
        visceral_fat_level=6.5,
        bmr_kcal=1655,
        subcutaneous_fat_pct=14.0,
        skeletal_muscle_arms_pct=40.5,
        skeletal_muscle_trunk_pct=30.4,
        skeletal_muscle_legs_pct=51.5,
        subcutaneous_fat_arms_pct=17.5,
        subcutaneous_fat_trunk_pct=12.6,
        subcutaneous_fat_legs_pct=18.5,
        bmi_rating="normal",
        body_fat_rating="normal",
        raw_payload_hex="00" * 48,
    )
    repo.ingest_scale_sync_result(
        ScaleSyncResult(
            device_mac=DUMMY_SCALE_MAC,
            driver_id="omron_krd703t_wlp",
            records=[rec1, rec2],
        ),
        now_utc=1_796_100_100,
    )
    # Newer manual weigh-in (e.g. while traveling)
    repo.create_body_weight_log(
        user_id=user.user_id,
        local_date="2026-12-05",
        weight_kg=72.5,
        measured_ts_utc=1_796_400_000,
        bmi=23.7,
        source="manual",
    )

    with repo.session() as sess:
        summary = query_body_metrics_summary(sess, user.user_id, range_key="30d")

    assert summary.weight_unit == "lb"
    assert summary.height_unit == "cm"
    assert summary.tape_unit == "in"
    assert summary.latest_weight is not None
    assert summary.latest_weight.source == "manual"
    assert summary.latest_scale_entry is not None
    assert summary.latest_scale_entry.source == "ble_scale"
    assert summary.latest_scale_entry.weight_kg == 73.0
    assert summary.composition is not None
    assert summary.composition.bmi_rating == "normal"
    assert summary.derived is not None
    assert len(summary.composition_trend) == 2
    assert summary.composition_trend[0].body_fat_pct == 20.0
    assert summary.composition_trend[1].body_fat_pct == 19.2
    assert summary.period_deltas is not None
    assert summary.period_deltas.weight_delta_kg == round(72.5 - 74.0, 2)
    assert summary.period_deltas.skeletal_muscle_arms_pct_delta == 0.5
    assert summary.period_deltas.subcutaneous_fat_trunk_pct_delta == -0.4
