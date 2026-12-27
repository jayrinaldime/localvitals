"""Tests for Epic 25 Story 25.1: additive high-res & new-biometric ORM tables."""

from __future__ import annotations

import pytest
from sqlalchemy import inspect
from sqlalchemy.exc import IntegrityError

from core.db.connection import get_sync_version_token
from core.db.models import (
    EXPORTABLE_TABLES,
    Activity1m,
    DailyReadinessMetric,
    DeviceAlarm,
    HeartRate1m,
    HeartRate1sBlock,
    SkinTemperature1m,
    SleepRespiratoryRate,
    SpO2Reading,
    Stress1m,
)
from core.db.repository import WatchRepository
from core.schemas import (
    Activity1mDTO,
    DailyReadinessMetricDTO,
    DeviceAlarmDTO,
    DeviceInfoDTO,
    HeartRate1mDTO,
    HeartRate1sBlockDTO,
    SkinTemperature1mDTO,
    SleepRespiratoryRateDTO,
    SpO2ReadingDTO,
    Stress1mDTO,
)

MAC = "AA:BB:CC:DD:EE:FF"


def _make_repo() -> tuple[WatchRepository, int]:
    repo = WatchRepository.from_config(db_url="sqlite:///:memory:")
    user = repo.create_user("Tester", timezone="UTC")
    repo.upsert_device(
        DeviceInfoDTO(device_mac=MAC, name="Amazfit Helio Strap"), now_utc=1700000000
    )
    repo.assign_device(MAC, user.user_id, now_utc=1700000000)
    return repo, user.user_id


def test_all_high_res_tables_created_and_registered() -> None:
    repo, _ = _make_repo()
    table_names = set(inspect(repo.engine).get_table_names())
    expected = {
        "heart_rate_1m",
        "heart_rate_1s_blocks",
        "activity_1m",
        "spo2_readings",
        "stress_1m",
        "skin_temperature_1m",
        "sleep_respiratory_rate",
        "daily_readiness_metrics",
        "device_alarms",
    }
    assert expected.issubset(table_names)
    assert expected.issubset(set(EXPORTABLE_TABLES.keys()))


def test_high_res_upserts_idempotent_and_update_token() -> None:
    repo, uid = _make_repo()
    with repo.session() as sess:
        tok0 = get_sync_version_token(sess, user_id=uid)

    # 1. HeartRate1m
    hr1m = [
        HeartRate1mDTO(
            device_mac=MAC,
            local_date="2026-12-27",
            minute_index=600,
            bucket_ts_utc=1798365600,
            tz_offset_min=0,
            avg_bpm=72,
            min_bpm=68,
            max_bpm=78,
            sample_count=60,
        )
    ]
    st1 = repo.upsert_heart_rate_1m(hr1m, fetched_raw=1, skipped_invalid=0, user_id=uid)
    assert (st1.inserted, st1.updated, st1.unchanged) == (1, 0, 0)
    st2 = repo.upsert_heart_rate_1m(hr1m, fetched_raw=1, skipped_invalid=0, user_id=uid)
    assert (st2.inserted, st2.updated, st2.unchanged) == (0, 0, 1)

    with repo.session() as sess:
        tok1 = get_sync_version_token(sess, user_id=uid)
    assert tok1 != tok0

    # 2. HeartRate1sBlock
    blob = bytes([70] * 300)
    blk = [
        HeartRate1sBlockDTO(
            device_mac=MAC,
            local_date="2026-12-27",
            slot_index=120,
            start_ts_utc=1798365600,
            tz_offset_min=0,
            sample_count=300,
            bpm_blob=blob,
        )
    ]
    st = repo.upsert_heart_rate_1s_blocks(blk, fetched_raw=1, skipped_invalid=0, user_id=uid)
    assert st.inserted == 1
    st_dup = repo.upsert_heart_rate_1s_blocks(blk, fetched_raw=1, skipped_invalid=0, user_id=uid)
    assert st_dup.unchanged == 1

    # 3. Activity1m
    act = [
        Activity1mDTO(
            device_mac=MAC,
            local_date="2026-12-27",
            minute_index=600,
            bucket_ts_utc=1798365600,
            tz_offset_min=0,
            steps=42,
            intensity=18,
            category_raw=1,
            wear_state="worn",
        )
    ]
    assert repo.upsert_activity_1m(act, fetched_raw=1, skipped_invalid=0, user_id=uid).inserted == 1
    assert (
        repo.upsert_activity_1m(act, fetched_raw=1, skipped_invalid=0, user_id=uid).unchanged == 1
    )

    # 4. SpO2Reading
    spo2 = [
        SpO2ReadingDTO(
            device_mac=MAC,
            measured_ts_utc=1798365600,
            local_date="2026-12-27",
            tz_offset_min=0,
            spo2_pct=98,
            source="allday_5m",
        )
    ]
    assert (
        repo.upsert_spo2_readings(spo2, fetched_raw=1, skipped_invalid=0, user_id=uid).inserted == 1
    )
    assert (
        repo.upsert_spo2_readings(spo2, fetched_raw=1, skipped_invalid=0, user_id=uid).unchanged
        == 1
    )

    # 5. Stress1m
    stress = [
        Stress1mDTO(
            device_mac=MAC,
            local_date="2026-12-27",
            minute_index=600,
            bucket_ts_utc=1798365600,
            tz_offset_min=0,
            stress_value=35,
        )
    ]
    assert (
        repo.upsert_stress_1m(stress, fetched_raw=1, skipped_invalid=0, user_id=uid).inserted == 1
    )
    assert (
        repo.upsert_stress_1m(stress, fetched_raw=1, skipped_invalid=0, user_id=uid).unchanged == 1
    )

    # 6. SkinTemperature1m
    skin = [
        SkinTemperature1mDTO(
            device_mac=MAC,
            local_date="2026-12-27",
            minute_index=600,
            bucket_ts_utc=1798365600,
            tz_offset_min=0,
            temp_c=33.45,
            flags=1,
        )
    ]
    assert (
        repo.upsert_skin_temperature_1m(
            skin, fetched_raw=1, skipped_invalid=0, user_id=uid
        ).inserted
        == 1
    )
    assert (
        repo.upsert_skin_temperature_1m(
            skin, fetched_raw=1, skipped_invalid=0, user_id=uid
        ).unchanged
        == 1
    )

    # 7. SleepRespiratoryRate
    resp = [
        SleepRespiratoryRateDTO(
            device_mac=MAC,
            measured_ts_utc=1798340000,
            local_date="2026-12-27",
            tz_offset_min=0,
            breaths_per_min=14.5,
            is_event=False,
            snr=25,
        )
    ]
    assert (
        repo.upsert_sleep_respiratory_rate(
            resp, fetched_raw=1, skipped_invalid=0, user_id=uid
        ).inserted
        == 1
    )
    assert (
        repo.upsert_sleep_respiratory_rate(
            resp, fetched_raw=1, skipped_invalid=0, user_id=uid
        ).unchanged
        == 1
    )

    # 8. DailyReadinessMetric partial merge
    r1 = DailyReadinessMetricDTO(
        device_mac=MAC,
        local_date="2026-12-27",
        resting_hr_bpm=54,
        pai_score=85.5,
        updated_utc=1798365600,
    )
    r2 = DailyReadinessMetricDTO(
        device_mac=MAC,
        local_date="2026-12-27",
        biocharge_score=82,
        osa_odi=1.2,
        updated_utc=1798365700,
    )
    assert (
        repo.upsert_daily_readiness_metrics(
            [r1], fetched_raw=1, skipped_invalid=0, user_id=uid
        ).inserted
        == 1
    )
    assert (
        repo.upsert_daily_readiness_metrics(
            [r2], fetched_raw=1, skipped_invalid=0, user_id=uid
        ).updated
        == 1
    )
    with repo.session() as sess:
        row = sess.get(DailyReadinessMetric, (uid, MAC, "2026-12-27"))
        assert row is not None
        assert row.resting_hr_bpm == 54
        assert row.pai_score == pytest.approx(85.5)
        assert row.biocharge_score == 82
        assert row.osa_odi == pytest.approx(1.2)
        tok2 = get_sync_version_token(sess, user_id=uid)
    assert tok2 != tok1

    # 9. DeviceAlarm
    alarm = DeviceAlarmDTO(
        device_mac=MAC,
        alarm_slot=0,
        hour=7,
        minute=30,
        repeat_mask=0x1F,
        enabled=True,
        snooze=True,
        title="Wake",
        updated_utc=1798365700,
    )
    assert repo.upsert_device_alarms([alarm]).inserted == 1
    assert repo.upsert_device_alarms([alarm]).unchanged == 1
    alarms = repo.get_device_alarms(MAC)
    assert len(alarms) == 1
    assert alarms[0].hour == 7 and alarms[0].minute == 30
    with repo.session() as sess:
        tok3 = get_sync_version_token(sess, user_id=uid)
    assert tok3 != tok2


def test_orm_check_constraints_enforced() -> None:
    repo, uid = _make_repo()
    with pytest.raises(IntegrityError), repo.session() as sess, sess.begin():
        sess.add(
            HeartRate1m(
                user_id=uid,
                source_device_mac=MAC,
                local_date="2026-12-27",
                minute_index=1500,  # invalid > 1439
                bucket_ts_utc=1798365600,
                tz_offset_min=0,
                avg_bpm=70,
                min_bpm=65,
                max_bpm=75,
                sample_count=1,
            )
        )
    with pytest.raises(IntegrityError), repo.session() as sess, sess.begin():
        sess.add(
            SkinTemperature1m(
                user_id=uid,
                source_device_mac=MAC,
                local_date="2026-12-27",
                minute_index=10,
                bucket_ts_utc=1798365600,
                tz_offset_min=0,
                temp_c=10.0,  # invalid < 20.0
                flags=0,
            )
        )
    # Keep imported ORM classes referenced for type-check clarity
    assert all(
        cls is not None
        for cls in (
            HeartRate1sBlock,
            Activity1m,
            SpO2Reading,
            Stress1m,
            SleepRespiratoryRate,
            DeviceAlarm,
        )
    )
