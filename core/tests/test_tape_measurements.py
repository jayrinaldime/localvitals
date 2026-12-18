"""Unit tests for body tape circumference analytics, ratios, Biggest Impact, and mobile sync."""

from __future__ import annotations

import uuid
from pathlib import Path

from core.db.connection import build_engine, build_session_factory, get_sync_version_token
from core.db.repository import WatchRepository
from core.queries.report import build_health_report
from core.queries.tape import (
    compute_navy_body_fat_pct,
    compute_whr,
    compute_whtr,
    query_body_measurements_summary,
)
from core.schemas import DeviceInfoDTO
from core.sync.mobile import (
    MobileBodyMeasurementItem,
    MobileBodyMeasurementSessionItem,
    MobileSyncPushRequest,
    MobileTapeCustomPartItem,
    MobileTapePresetItem,
    apply_mobile_push,
    build_mobile_pull,
)


def test_whtr_whr_and_navy_bf_math() -> None:
    ratio, status = compute_whtr(80.0, 175.0)
    assert ratio == 0.457
    assert status == "healthy"

    assert compute_whtr(95.0, 175.0)[1] == "increased_risk"
    assert compute_whtr(110.0, 175.0)[1] == "high_risk"
    assert compute_whr(80.0, 96.0) == 0.83

    male_bf = compute_navy_body_fat_pct(
        height_cm=178.0, neck_cm=38.0, waist_cm=86.0, hip_cm=None, sex="male"
    )
    assert male_bf is not None and 10.0 < male_bf < 22.0

    female_bf = compute_navy_body_fat_pct(
        height_cm=165.0, neck_cm=33.0, waist_cm=72.0, hip_cm=96.0, sex="female"
    )
    assert female_bf is not None and 15.0 < female_bf < 30.0


def test_tape_summary_deltas_symmetry_and_biggest_impact(tmp_path: Path) -> None:
    db_path = tmp_path / "tape.db"
    engine = build_engine(f"sqlite:///{db_path}")
    repo = WatchRepository(engine)
    user = repo.create_user(
        slug="alex",
        display_name="Alex",
        unit_system="imperial",
        tape_unit="in",
        height_cm=178.0,
        sex="male",
        is_default=True,
    )

    repo.upsert_custom_tape_part(user_id=user.user_id, slot_key="custom_1", label="L Forearm")
    repo.upsert_tape_preset(
        user_id=user.user_id,
        name="Arm Day",
        part_keys=["left_arm", "right_arm", "custom_1"],
        sort_order=1,
    )

    repo.create_body_measurement_session(
        user_id=user.user_id,
        local_date="2026-10-01",
        measured_ts_utc=1_760_000_000,
        source="ble_tape_measure",
        parts={
            "neck": 38.0,
            "waist": 90.0,
            "hip": 98.0,
            "chest": 102.0,
            "left_arm": 34.0,
            "right_arm": 34.5,
            "custom_1": 28.0,
        },
    )
    repo.create_body_measurement_session(
        user_id=user.user_id,
        local_date="2026-10-25",
        measured_ts_utc=1_762_000_000,
        source="ble_tape_measure",
        parts={
            "neck": 38.0,
            "waist": 85.0,
            "hip": 96.0,
            "chest": 103.5,
            "left_arm": 34.2,
            "right_arm": 34.8,
            "custom_1": 28.4,
        },
    )

    with repo.session() as sess:
        summary_30d = query_body_measurements_summary(sess, user.user_id, range_key="30d")
        assert summary_30d.tape_unit == "in"
        assert summary_30d.session_count == 2
        assert summary_30d.latest_parts["waist"].latest_cm == 85.0
        assert summary_30d.latest_parts["waist"].delta_cm == -5.0
        assert summary_30d.latest_parts["waist"].delta_pct == -5.6
        assert summary_30d.latest_parts["custom_1"].label == "L Forearm"
        assert summary_30d.ratios.whtr == 0.478
        assert summary_30d.ratios.whr == 0.89
        assert summary_30d.ratios.chest_to_waist == 1.22
        assert summary_30d.ratios.navy_body_fat_pct is not None

        biceps = next(s for s in summary_30d.limb_symmetry if s.limb == "biceps")
        assert biceps.left_cm == 34.2
        assert biceps.right_cm == 34.8
        assert biceps.diff_cm == 0.6

        assert summary_30d.biggest_impact[0].part_key == "waist"
        assert len(summary_30d.presets) == 1
        assert summary_30d.presets[0].name == "Arm Day"

        summary_1d = query_body_measurements_summary(sess, user.user_id, range_key="1d")
        assert summary_1d.latest_parts["waist"].delta_cm == -5.0

    repo.upsert_device(
        DeviceInfoDTO(device_mac="AA:BB:CC:DD:EE:FF", name="HK13_XXXX"),
        now_utc=1_762_000_000,
    )
    repo.assign_device(device_mac="AA:BB:CC:DD:EE:FF", user_id=user.user_id, now_utc=1_762_000_000)
    with repo.session() as sess:
        report = build_health_report(sess, user_ref="alex")
        assert report["body_metrics"]["tape_measurements"]["session_count"] == 2
        assert report["body_metrics"]["tape_measurements"]["ratios"]["whr"] == 0.89


def test_mobile_sync_tape_push_pull_lww_and_tombstones(tmp_path: Path) -> None:
    db_path = tmp_path / "sync_tape.db"
    db_url = f"sqlite:///{db_path}"
    engine = build_engine(db_url)
    repo = WatchRepository(engine)
    user = repo.create_user(slug="u1", display_name="User 1", is_default=True)
    sf = build_session_factory(engine)

    s_uuid = str(uuid.uuid4())
    m_uuid = str(uuid.uuid4())
    cp_uuid = str(uuid.uuid4())
    pr_uuid = str(uuid.uuid4())

    with sf() as sess:
        v0 = get_sync_version_token(sess, user_id=user.user_id)

    push_req = MobileSyncPushRequest(
        client_id="android-1",
        body_measurement_sessions=[
            MobileBodyMeasurementSessionItem(
                client_uuid=s_uuid,
                local_date="2026-12-01",
                measured_ts_utc=1_764_500_000,
                source="ble_tape_measure",
                notes="Morning check",
                created_utc=1_764_500_000,
                updated_utc=1_764_500_100,
            )
        ],
        body_measurements=[
            MobileBodyMeasurementItem(
                client_uuid=m_uuid,
                session_client_uuid=s_uuid,
                part_key="waist",
                value_cm=82.5,
                source="ble_tape_measure",
                created_utc=1_764_500_000,
                updated_utc=1_764_500_100,
            )
        ],
        body_tape_custom_parts=[
            MobileTapeCustomPartItem(
                client_uuid=cp_uuid,
                slot_key="custom_1",
                label="Wrist",
                created_utc=1_764_500_000,
                updated_utc=1_764_500_100,
            )
        ],
        body_tape_presets=[
            MobileTapePresetItem(
                client_uuid=pr_uuid,
                name="Core",
                part_keys=["waist", "abdomen", "hip"],
                sort_order=0,
                created_utc=1_764_500_000,
                updated_utc=1_764_500_100,
            )
        ],
    )
    res = apply_mobile_push(repo, user.user_id, push_req, now_utc=1_764_500_200)
    assert res.accepted_counts["body_measurement_sessions"] == 1
    assert res.accepted_counts["body_measurements"] == 1
    assert res.accepted_counts["body_tape_custom_parts"] == 1
    assert res.accepted_counts["body_tape_presets"] == 1

    with sf() as sess:
        v1 = get_sync_version_token(sess, user_id=user.user_id)
        assert v1 != v0
        pull = build_mobile_pull(
            sess, user.user_id, since_utc=0, retention_days=30, client_id="android-1"
        )
        assert len(pull.body_measurement_sessions) == 1
        assert len(pull.body_measurements) == 1
        assert pull.body_measurements[0].value_cm == 82.5
        assert len(pull.body_tape_custom_parts) == 1
        assert pull.body_tape_custom_parts[0].label == "Wrist"
        assert len(pull.body_tape_presets) == 1
        assert pull.body_tape_presets[0].part_keys == ["waist", "abdomen", "hip"]

    # Stale update rejected; newer tombstone accepted
    stale_push = MobileSyncPushRequest(
        client_id="android-2",
        body_measurements=[
            MobileBodyMeasurementItem(
                client_uuid=m_uuid,
                session_client_uuid=s_uuid,
                part_key="waist",
                value_cm=99.0,
                source="manual",
                created_utc=1_764_500_000,
                updated_utc=1_764_500_050,
            )
        ],
    )
    res_stale = apply_mobile_push(repo, user.user_id, stale_push, now_utc=1_764_500_300)
    assert res_stale.conflicts_resolved == 1

    del_push = MobileSyncPushRequest(
        client_id="android-1",
        body_measurement_sessions=[
            MobileBodyMeasurementSessionItem(
                client_uuid=s_uuid,
                local_date="2026-12-01",
                measured_ts_utc=1_764_500_000,
                source="ble_tape_measure",
                notes="Morning check",
                created_utc=1_764_500_000,
                updated_utc=1_764_500_500,
                deleted_utc=1_764_500_500,
            )
        ],
    )
    apply_mobile_push(repo, user.user_id, del_push, now_utc=1_764_500_500)
    with sf() as sess:
        pull2 = build_mobile_pull(
            sess, user.user_id, since_utc=1_764_500_200, retention_days=30, client_id="android-1"
        )
        assert len(pull2.body_measurement_sessions) == 1
        assert pull2.body_measurement_sessions[0].deleted_utc == 1_764_500_500
