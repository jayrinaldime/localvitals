"""Tests for Epic 25 Story 25.2: full-stream decoders, auto-workouts, alarms & profile sync."""

from __future__ import annotations

import asyncio
import datetime
import json
import struct
from pathlib import Path

from sqlalchemy import select
from twins.helio_strap_twin import FIXTURES_DIR, HelioStrapVirtualTwin

from core.ble.zepp.constants import DRIVER_ID_ZEPP_HELIO_STRAP, GDSP_STREAM_AF_RESULT
from core.ble.zepp.controls import (
    ZeppAlarmRecord,
    build_alarm_add_payload,
    build_alarm_clear_payload,
    build_alarm_delete_payload,
    build_alarm_list_query,
    build_readiness_score_query,
    build_user_info_read,
    build_user_info_write,
)
from core.ble.zepp.decoders import (
    decode_af_result_0x11,
    decode_daily_max_hr_0x3d,
    decode_gps_detail_0x06,
    decode_gps_summary_0x05,
    decode_iwdc_sport_hr_0x55,
    decode_osa_event_0x27,
    decode_osa_result_0x4a,
    decode_osa_spo2_0x26,
    decode_pai_0x0d,
    decode_recovery_hr_0x46,
    decode_resp_rate_0x38,
    decode_rhr_0x3a,
    decode_sechrv2_0x57,
    decode_sports_effect_0x3b,
    decode_today_activity_ext_0x58,
    decode_wrist_temp_0x2e,
)
from core.ble.zepp.driver import ZeppHelioStrapDriver
from core.db.connection import build_engine
from core.db.models import (
    Activity1m,
    DailyReadinessMetric,
    DeviceAlert,
    HeartRate1m,
    HeartRate1sBlock,
    SkinTemperature1m,
    SleepRespiratoryRate,
    SpO2Reading,
    Stress1m,
    WorkoutHrSample,
    WorkoutSession,
)
from core.db.repository import WatchRepository
from core.schemas import DeviceAlarmDTO

HELIO_MAC = "AA:BB:CC:DD:EE:01"


def test_all_milestone2_decoders_match_golden_fixtures() -> None:
    gdsp_fx = json.loads((FIXTURES_DIR / "gdsp_streams.json").read_text())["streams"]
    ctrl_fx = json.loads((FIXTURES_DIR / "control_modules.json").read_text())

    # 0x55 iwdc_sport_record
    s55 = decode_iwdc_sport_hr_0x55(bytes.fromhex(gdsp_fx["0x55"]["raw_hex"]))
    assert len(s55) == gdsp_fx["0x55"]["expected_count"]
    assert [r.bpm for r in s55] == gdsp_fx["0x55"]["expected_bpm"]

    # 0x57 sechrv2
    s57 = decode_sechrv2_0x57(bytes.fromhex(gdsp_fx["0x57"]["raw_hex"]))
    assert len(s57) == 1
    assert s57[0].start_ts_utc == gdsp_fx["0x57"]["expected"][0]["start_ts"]
    assert s57[0].sample_count == gdsp_fx["0x57"]["expected"][0]["count"]
    assert [b for b in s57[0].bpm_bytes if 30 <= b <= 240] == gdsp_fx["0x57"]["expected"][0][
        "valid_bpm"
    ]

    # 0x2E wrist temp
    s2e = decode_wrist_temp_0x2e(
        bytes.fromhex(gdsp_fx["0x2e"]["raw_hex"]), gdsp_fx["0x2e"]["start_ts"]
    )
    assert [r.temp_c for r in s2e] == gdsp_fx["0x2e"]["expected_temps_c"]

    # 0x38 respiratory rate
    s38 = decode_resp_rate_0x38(bytes.fromhex(gdsp_fx["0x38"]["raw_hex"]))
    assert [(r.ts_utc, int(r.breaths_per_min)) for r in s38] == [
        (1768442400, 14),
        (1768442700, 15),
    ]

    # 0x3A RHR & 0x3D Daily Max HR
    s3a = decode_rhr_0x3a(bytes.fromhex(gdsp_fx["0x3a"]["raw_hex"]))
    assert len(s3a) == 1 and s3a[0].rhr_bpm == 54
    s3d = decode_daily_max_hr_0x3d(bytes.fromhex(gdsp_fx["0x3d"]["raw_hex"]))
    assert len(s3d) == 1 and s3d[0].max_hr_bpm == 152

    # 0x0D PAI v5
    s0d = decode_pai_0x0d(bytes.fromhex(gdsp_fx["0x0d"]["raw_hex"]))
    assert len(s0d) == 1
    assert (s0d[0].version, s0d[0].daily_pai, s0d[0].total_pai, s0d[0].rest_hr, s0d[0].max_hr) == (
        5,
        18.0,
        30.5,
        55,
        185,
    )

    # 0x58 today_activity_extended
    s58 = decode_today_activity_ext_0x58(
        bytes.fromhex(gdsp_fx["0x58"]["raw_hex"]), gdsp_fx["0x58"]["start_ts"]
    )
    assert len(s58) == gdsp_fx["0x58"]["expected_count"]
    assert s58[0].steps == gdsp_fx["0x58"]["expected_first_steps"]
    assert s58[0].distance_cm == gdsp_fx["0x58"]["expected_first_distance_cm"]

    # 0x11 AFib
    s11 = decode_af_result_0x11(bytes.fromhex(gdsp_fx["0x11"]["raw_hex"]))
    assert len(s11) == 1 and s11[0].result_code == 0 and not s11[0].is_afib_positive
    assert decode_af_result_0x11(b"\x01\x00\x00\x00\x01")[0].is_afib_positive
    assert not decode_af_result_0x11(b"\x01\x00\x00\x00\x02")[0].is_afib_positive  # NORMAL
    assert not decode_af_result_0x11(b"\x01\x00\x00\x00\x03")[0].is_afib_positive  # BAD_SIGNAL

    # 0x27 OSA event: 0x80 (signed -128) is INVALID_BYTE sentinel and must be ignored
    osa_invalid = b"\x02" + b"\x01\x00\x00\x00\x80" + b"\x00" * 480
    assert decode_osa_event_0x27(osa_invalid) == []
    osa_valid = b"\x02" + b"\x01\x00\x00\x00\x04" + b"\x00" * 480
    assert decode_osa_event_0x27(osa_valid)[0].spo2_decrease == 4

    # 0x46 Recovery HR
    s46 = decode_recovery_hr_0x46(bytes.fromhex(gdsp_fx["0x46"]["raw_hex"]))
    assert len(s46) == 1 and s46[0].samples == [135, 118, 102]

    # 0x06 GPS detail TLV
    s06 = decode_gps_detail_0x06(bytes.fromhex(gdsp_fx["0x06"]["raw_hex"]))
    assert s06.hr_samples == [
        (1768471200000, 110),
        (1768471201000, 114),
        (1768471202000, 118),
    ]

    # Synthetic 0x26 OSA SpO2, 0x27 OSA event, 0x4A OSA result
    rec26 = bytearray(31)
    rec26[0] = 0x02
    struct.pack_into("<IBB", rec26, 1, 1768440000, 91, 1)
    assert decode_osa_spo2_0x26(bytes(rec26))[0].spo2_pct == 91

    rec27 = bytearray(486)
    rec27[0] = 0x02
    struct.pack_into("<IB", rec27, 1, 1768440100, 5)
    assert decode_osa_event_0x27(bytes(rec27))[0].spo2_decrease == 5

    rec4a = bytearray(2896)
    struct.pack_into("<IIIBBBB", rec4a, 0, 1768435200, 25000, 350, 92, 1, 1, 4)
    res4a = decode_osa_result_0x4a(bytes(rec4a))[0]
    assert res4a.odi_refined == 3.5 and res4a.odi_score == 92

    # Synthetic 0x05 & 0x3B Protobuf decoders
    # 0x05: f2={f1: 1768471200}, f7={f1: 1800}
    def _varint(n: int) -> bytes:
        out = bytearray()
        while True:
            b = n & 0x7F
            n >>= 7
            out.append(b | (0x80 if n else 0))
            if not n:
                return bytes(out)

    f2_inner = b"\x08" + _varint(1768471200)
    f7_inner = b"\x08" + _varint(1800)
    raw05 = (
        b"\x00\x80"
        + b"\x12"
        + _varint(len(f2_inner))
        + f2_inner
        + b"\x3a"
        + _varint(len(f7_inner))
        + f7_inner
    )
    s05 = decode_gps_summary_0x05(raw05)
    assert len(s05) == 1 and s05[0].start_ts_utc == 1768471200 and s05[0].duration_sec == 1800

    raw3b = b"\x18\x01\x20\x96\x01\x45" + struct.pack("<f", 3.4)
    s3b = decode_sports_effect_0x3b(raw3b)
    assert s3b is not None and s3b.activity_class == 1 and s3b.max_hr == 150

    # Control module wire fixtures (Mod 15, Mod 23, Mod 73)
    assert build_alarm_list_query().hex() == ctrl_fx["mod_15_alarms"]["list_alarms_hex"]
    alarm_add = build_alarm_add_payload(
        [
            ZeppAlarmRecord(
                alarm_id=0,
                hour=7,
                minute=30,
                repeat_mask=0x7F,
                enabled=True,
                snooze=True,
                title="Wake",
            )
        ]
    )
    assert alarm_add.hex() == ctrl_fx["mod_15_alarms"]["add_daily_0730_hex"]
    assert build_alarm_delete_payload([0]).hex() == ctrl_fx["mod_15_alarms"]["delete_slot_0_hex"]
    assert build_alarm_clear_payload().hex() == ctrl_fx["mod_15_alarms"]["clear_all_hex"]

    assert build_user_info_read().hex() == ctrl_fx["mod_23_user_info"]["read_all_hex"]
    assert (
        build_user_info_write(
            birth_date="1995-06-15", sex="male", height_cm=175.0, weight_kg=70.0
        ).hex()
        == ctrl_fx["mod_23_user_info"]["write_biometrics_hex"]
    )
    assert (
        build_readiness_score_query(1768435200).hex()
        == ctrl_fx["mod_73_readiness"]["query_score_hex"]
    )


def test_helio_virtual_twin_full_stream_ingest_and_auto_workout_dedup(tmp_path: Path) -> None:
    engine = build_engine(db_path=tmp_path / "helio_m2.db")
    repo = WatchRepository(engine)
    user = repo.create_user(
        display_name="Runner",
        slug="runner",
        birth_date="1995-06-15",
        sex="male",
        height_cm=175.0,
        is_default=True,
    )
    repo.set_device_driver_and_interval(
        HELIO_MAC, driver_id=DRIVER_ID_ZEPP_HELIO_STRAP, sync_interval_minutes=15, name="Helio"
    )
    repo.assign_device(HELIO_MAC, user.user_id)

    # Queue a desired alarm on slot 0
    repo.upsert_device_alarms(
        [
            DeviceAlarmDTO(
                device_mac=HELIO_MAC,
                alarm_slot=0,
                hour=6,
                minute=45,
                repeat_mask=0x1F,
                enabled=True,
                snooze=True,
                title="Morning",
                desired_state_json=json.dumps(
                    {
                        "hour": 6,
                        "minute": 45,
                        "repeat_mask": 0x1F,
                        "enabled": True,
                        "snooze": True,
                        "title": "Morning",
                    }
                ),
                updated_utc=1768435200,
            )
        ]
    )

    twin = HelioStrapVirtualTwin(mtu=64, inject_unsolicited_push=False)
    # Inject a positive AFib event (code=1) to verify device_alerts surfacing
    twin._gdsp_streams[GDSP_STREAM_AF_RESULT] = (
        1768435200,
        struct.pack("<IB", 1768449600, 1),
    )

    driver = ZeppHelioStrapDriver()
    now_local = datetime.datetime(2026, 1, 15, 12, 0, 0, tzinfo=datetime.UTC)

    res1 = asyncio.run(
        driver.sync_with_transport(
            repo,
            twin,
            device_mac=HELIO_MAC,
            auth_key=twin.auth_key,
            user_id=user.user_id,
            now_local=now_local,
        )
    )
    assert res1.status == "completed"
    # Alarm pushed to strap Mod 15 & biometrics pushed to Mod 23
    assert 0 in twin.alarms and twin.alarms[0].hour == 6 and twin.alarms[0].minute == 45
    assert len(twin.user_info_writes) == 1

    with repo.session() as sess:
        assert len(sess.scalars(select(HeartRate1m)).all()) >= 2
        assert len(sess.scalars(select(HeartRate1sBlock)).all()) == 1
        assert len(sess.scalars(select(Activity1m)).all()) == 3
        assert len(sess.scalars(select(SpO2Reading)).all()) == 2
        assert len(sess.scalars(select(Stress1m)).all()) == 2
        assert len(sess.scalars(select(SkinTemperature1m)).all()) == 2
        assert len(sess.scalars(select(SleepRespiratoryRate)).all()) == 2

        readiness_rows = list(sess.scalars(select(DailyReadinessMetric)).all())
        assert len(readiness_rows) >= 1
        r0 = next(r for r in readiness_rows if r.local_date == "2026-01-15")
        assert r0.resting_hr_bpm == 54
        assert r0.max_exercise_hr_bpm == 152
        assert r0.biocharge_score == 84
        assert r0.overnight_hrv_rmssd == 50.0
        assert r0.overnight_hrv_sdnn == 64.0
        assert r0.afib_event_count == 1
        assert r0.avg_skin_temp_c == 31.32 or r0.avg_skin_temp_c == 31.33

        alerts = list(sess.scalars(select(DeviceAlert)).all())
        assert any(a.alert_type == "afib" for a in alerts)

        workouts = list(sess.scalars(select(WorkoutSession)).all())
        assert len(workouts) == 1
        assert workouts[0].source_device_mac == HELIO_MAC
        hr_samples = list(sess.scalars(select(WorkoutHrSample)).all())
        assert len(hr_samples) == 3

    # Sync #2: idempotent & user_info NOT re-written because profile hash is unchanged
    res2 = asyncio.run(
        driver.sync_with_transport(
            repo,
            twin,
            device_mac=HELIO_MAC,
            auth_key=twin.auth_key,
            user_id=user.user_id,
            now_local=now_local,
        )
    )
    assert res2.status == "completed"
    assert len(twin.user_info_writes) == 1
    with repo.session() as sess:
        assert len(sess.scalars(select(WorkoutSession)).all()) == 1

    # Overlap deduplication test: overlapping phone workout prevents duplicate auto-workout
    sid, st = repo.upsert_auto_workout_session(
        user_id=user.user_id,
        device_mac="AA:BB:CC:DD:EE:99",
        local_date="2026-01-15",
        tz_offset_min=0,
        workout_type="cardio",
        workout_subtype="auto_wearable",
        title="Overlapping Session",
        start_ts_utc=1768471200 + 1,
        end_ts_utc=1768471200 + 120,
        active_duration_sec=119,
        now_utc=1768472000,
    )
    assert st == "skipped_overlap" and sid is not None

    # Distinct non-overlapping auto-workout IS inserted
    sid2, st2 = repo.upsert_auto_workout_session(
        user_id=user.user_id,
        device_mac=HELIO_MAC,
        local_date="2026-01-15",
        tz_offset_min=0,
        workout_type="cardio",
        workout_subtype="auto_wearable",
        title="Evening Walk",
        start_ts_utc=1768480000,
        end_ts_utc=1768481800,
        active_duration_sec=1800,
        now_utc=1768482000,
    )
    assert st2 == "inserted" and sid2 is not None
    engine.dispose()
