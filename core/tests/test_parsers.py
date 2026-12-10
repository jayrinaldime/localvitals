"""Unit tests for all watch protocol parsers using verified HK13_XXXX hex fixtures."""

from __future__ import annotations

import datetime

import pytest
from pydantic import ValidationError

from core.ble.framer import build_16b_cmd
from core.protocol.activity import StepDetailsCollector, parse_today_totals
from core.protocol.bcd import to_bcd
from core.protocol.heart_rate import HeartRate5mCollector
from core.protocol.live import parse_live_packet
from core.protocol.push import parse_push_packet
from core.protocol.settings import (
    build_hr_config_write,
    parse_hr_config,
    parse_hrv_config,
    parse_spo2_config,
    parse_stress_config,
)
from core.protocol.sleep import parse_sleep_bigdata
from core.protocol.spo2 import parse_hourly_spo2, parse_manual_spo2
from core.protocol.stress_hrv import Series30mCollector
from core.protocol.system import (
    parse_battery_response,
    parse_extended_caps,
    parse_primary_caps,
)
from core.protocol.workout import (
    WORKOUT_ACTION_PAUSE,
    WORKOUT_ACTION_RESUME,
    WORKOUT_ACTION_START,
    WORKOUT_ACTION_STOP,
    WORKOUT_SPORT_RUNNING,
    WORKOUT_SPORT_WORKOUT,
    WORKOUT_STATUS_PAUSED,
    WORKOUT_STATUS_RESUMED,
    WORKOUT_STATUS_RUNNING,
    build_workout_control,
    parse_live_workout_telemetry,
)
from core.schemas import HRConfigDTO, SpO2HourlyDTO

MAC = "AA:BB:CC:DD:EE:FF"


def test_hk13_live_capability_bitmasks() -> None:
    # Actual raw replies from docs/watch_capability_investigation.md
    resp_01 = bytes.fromhex("01 00 00 01 12 00 00 00 00 01 00 20 00 00 30 65")
    resp_3c = bytes.fromhex("3c 00 40 00 20 00 00 00 00 00 00 00 00 00 00 9c")

    p_caps = parse_primary_caps(resp_01[1:15])
    assert p_caps.heart_rate is True
    assert p_caps.sleep is True
    assert p_caps.spo2 is True
    assert p_caps.blood_pressure is False
    assert p_caps.new_sleep_0x27 is True
    assert p_caps.app_measure_0x69 is True
    assert p_caps.stress is True
    assert p_caps.hrv is True
    assert p_caps.screen_width == 0 and p_caps.screen_height == 0

    e_caps = parse_extended_caps(resp_3c[1:15])
    assert e_caps.screenless is True
    assert e_caps.notifications is True
    assert e_caps.alarm is False
    assert e_caps.ecg is False


def test_battery_and_sensor_configs() -> None:
    resp_bat = bytes.fromhex("03 63 01 00 00 00 00 00 00 00 00 00 00 00 00 67")
    bat = parse_battery_response(MAC, resp_bat[1:15], recorded_ts_utc=1_700_000_000)
    assert bat.level_pct == 99
    assert bat.is_charging is True

    resp_hr = bytes.fromhex("16 01 01 0a 05 00 00 00 00 00 00 00 00 00 00 27")
    hr_cfg = parse_hr_config(resp_hr[1:15])
    assert hr_cfg.enabled is True
    assert hr_cfg.interval_min == 10

    write_payload = build_hr_config_write(
        HRConfigDTO(enabled=False, interval_min=10, high_hr_threshold=160, warning_switch=2)
    )
    assert write_payload[0] == 0x02
    assert write_payload[1] == 0x02  # OFF must be 0x02, not 0x00!

    assert parse_spo2_config(
        bytes.fromhex("2c 01 01 00 00 00 00 00 00 00 00 00 00 00 00 2e")[1:15]
    ).enabled
    assert parse_stress_config(
        bytes.fromhex("36 01 01 00 00 00 00 00 00 00 00 00 00 00 00 38")[1:15]
    ).enabled
    assert parse_hrv_config(
        bytes.fromhex("38 01 01 00 00 00 00 00 00 00 00 00 00 00 00 3a")[1:15]
    ).enabled


def test_activity_0x48_and_0x43() -> None:
    # 0x48: 1234 steps, 100 running, 560 cal, 950 m, 25 min active
    p48 = (
        (1234).to_bytes(3, "big")
        + (100).to_bytes(3, "big")
        + (560).to_bytes(3, "big")
        + (950).to_bytes(3, "big")
        + (25).to_bytes(2, "big")
    )
    daily = parse_today_totals(MAC, p48, datetime.date(2026, 11, 28), updated_utc=1_700_000_000)
    assert daily.total_steps == 1234
    assert daily.running_steps == 100
    assert daily.active_seconds == 1500

    # 0x43: header with cal_x10=1, then 1 slot packet
    collector = StepDetailsCollector(MAC, tz_offset_min=540)
    header = bytes([0xF0, 0x00, 0x01]) + bytes(11)
    assert collector.feed(header) is True
    slot_pkt = (
        bytes([to_bcd(26), to_bcd(11), to_bcd(28), 32, 0, 1])
        + (12).to_bytes(2, "little")
        + (450).to_bytes(2, "little")
        + (320).to_bytes(2, "little")
        + bytes(2)
    )
    assert collector.feed(slot_pkt) is False
    assert len(collector.records) == 1
    assert collector.records[0].steps == 450
    assert collector.records[0].calories == 120  # scaled x10
    assert collector.records[0].distance_m == 320


def test_hr_0x15_collector() -> None:
    collector = HeartRate5mCollector(
        MAC, datetime.date(2026, 11, 28), day_offset=1, tz_offset_min=540
    )
    assert collector.feed(bytes([0x00, 3, 5]) + bytes(11)) is True
    assert collector.feed(bytes([0x01, 0, 0, 0, 0, 62, 64, 0, 70, 72, 0, 0, 0, 0])) is True
    assert collector.feed(bytes([0x02, 75, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0])) is False
    valid, fetched_raw, skipped = collector.finalize()
    assert fetched_raw == 22
    assert len(valid) == 5
    assert skipped == 17
    assert [r.bpm for r in valid] == [62, 64, 70, 72, 75]


def test_sleep_0x27_and_spo2_0x2a_0x49_and_stress_hrv() -> None:
    # Sleep block: count=1, dayOffset=0, dataLen=12 (4B hdr + 4 pairs), start=135, end=420 (07:00)
    # Raw watch codes (e8/H1.java): 3=deep 90m, 2=light 120m, 4=rem 60m, 5=awake 15m -> 285m total
    block = (
        bytes([0, 12])
        + (135).to_bytes(2, "little")
        + (420).to_bytes(2, "little")
        + bytes([3, 90, 2, 120, 4, 60, 5, 15])
    )
    sleep_payload = bytes([1]) + block
    sessions, f_raw, skip = parse_sleep_bigdata(
        MAC, sleep_payload, datetime.date(2026, 11, 28), tz_offset_min=540
    )
    assert f_raw == 1 and skip == 0 and len(sessions) == 1
    assert sessions[0].total_min == 285
    assert sessions[0].deep_min == 90
    assert sessions[0].light_min == 120
    assert sessions[0].rem_min == 60
    assert sessions[0].awake_min == 15
    assert len(sessions[0].segments) == 4

    # Hourly SpO2 0x2A: 1 day (49 bytes), hour 8 -> max=99, min=96
    spo2_rec = bytearray(49)
    spo2_rec[0] = 0
    spo2_rec[1 + 8 * 2] = 99
    spo2_rec[2 + 8 * 2] = 96
    spo2_rows, _, _ = parse_hourly_spo2(
        MAC, bytes(spo2_rec), datetime.date(2026, 11, 28), tz_offset_min=540
    )
    assert len(spo2_rows) == 1
    assert spo2_rows[0].hour_index == 8
    assert spo2_rows[0].min_spo2 == 96 and spo2_rows[0].max_spo2 == 99

    # Manual SpO2 0x49: dayOffset=0, minute=615 (10:15), value=98
    m_payload = bytes([0]) + (615).to_bytes(2, "little") + bytes([98])
    m_rows, _, _ = parse_manual_spo2(MAC, m_payload, datetime.date(2026, 11, 28), tz_offset_min=540)
    assert len(m_rows) == 1 and m_rows[0].value == 98.0

    # Stress 0x37 & HRV 0x39
    col2 = Series30mCollector(0)
    assert col2.feed(bytes([0x00, 3, 30]) + bytes(11)) is True
    assert col2.feed(bytes([0x01, 0, 25, 35, 0, 55]) + bytes(8)) is True
    assert col2.feed(bytes([0x02, 42]) + bytes(12)) is False
    st_rows, _, _ = col2.to_stress_records(MAC, datetime.date(2026, 11, 28), tz_offset_min=540)
    assert [r.stress_value for r in st_rows] == [25, 35, 55, 42]


def test_live_push_and_pydantic_validation() -> None:
    live_pkt = build_16b_cmd(0x69, bytes([1, 0, 72, 118, 76]))
    frame = parse_live_packet(live_pkt)
    assert (
        frame is not None and frame.value == 72 and not frame.is_stop and frame.error_label == "ok"
    )

    not_worn_pkt = build_16b_cmd(0x69, bytes([1, 2, 0]))
    nw_frame = parse_live_packet(not_worn_pkt)
    assert nw_frame is not None and nw_frame.error_label == "not_worn"

    err_pkt = build_16b_cmd(0x69, bytes([1, 1, 0]))
    err_frame = parse_live_packet(err_pkt)
    assert err_frame is not None and err_frame.error_label == "device_error"

    push_pkt = build_16b_cmd(0x73, bytes([0x31, 175]))
    ev = parse_push_packet(push_pkt)
    assert ev.event_name == "high_hr_alert" and ev.high_hr_bpm == 175

    with pytest.raises(ValidationError):
        SpO2HourlyDTO(
            device_mac=MAC,
            local_date="2026-11-28",
            hour_index=5,
            bucket_ts_utc=1_700_000_000,
            tz_offset_min=540,
            min_spo2=99,
            max_spo2=95,  # invalid: min > max
        )


def test_workout_0x77_0x78_codecs() -> None:
    start_running = build_16b_cmd(
        0x77, build_workout_control(WORKOUT_ACTION_START, WORKOUT_SPORT_RUNNING)
    )
    assert start_running.hex() == "7701070000000000000000000000007f"

    pause_workout = build_16b_cmd(
        0x77, build_workout_control(WORKOUT_ACTION_PAUSE, WORKOUT_SPORT_WORKOUT)
    )
    assert pause_workout.hex() == "77020a00000000000000000000000083"

    resume_workout = build_16b_cmd(
        0x77, build_workout_control(WORKOUT_ACTION_RESUME, WORKOUT_SPORT_WORKOUT)
    )
    assert resume_workout.hex() == "77030a00000000000000000000000084"

    stop_workout = build_16b_cmd(
        0x77, build_workout_control(WORKOUT_ACTION_STOP, WORKOUT_SPORT_WORKOUT)
    )
    assert stop_workout.hex() == "77040a00000000000000000000000085"

    # 0x78 big-endian telemetry:
    # sportType=7 (Running), status=1 (Running), duration=1845s (0x0735), hr=148 (0x94),
    # steps=4210 (0x001072), distance=3150m (0x000C4E), calories_cal=215400 (0x034968 -> 215 kcal)
    payload14 = bytes(
        [
            WORKOUT_SPORT_RUNNING,
            WORKOUT_STATUS_RUNNING,
            0x07,
            0x35,
            148,
            0x00,
            0x10,
            0x72,
            0x00,
            0x0C,
            0x4E,
            0x03,
            0x49,
            0x68,
        ]
    )
    frame_78 = build_16b_cmd(0x78, payload14)
    parsed = parse_live_workout_telemetry(frame_78)
    assert parsed.sport_type == 7
    assert parsed.status == WORKOUT_STATUS_RUNNING
    assert parsed.status_label == "running"
    assert parsed.duration_sec == 1845
    assert parsed.heart_rate_bpm == 148
    assert parsed.steps == 4210
    assert parsed.distance_m == 3150
    assert parsed.calories_cal == 215400
    assert parsed.calories_kcal == 215

    paused_payload = bytes(
        [10, WORKOUT_STATUS_PAUSED, 0x00, 0x3C, 112, 0, 0, 0, 0, 0, 0, 0x00, 0x27, 0x10]
    )
    parsed_paused = parse_live_workout_telemetry(paused_payload)
    assert parsed_paused.status_label == "paused"
    assert parsed_paused.calories_kcal == 10

    resumed_payload = bytes(
        [10, WORKOUT_STATUS_RESUMED, 0x00, 0x3D, 118, 0, 0, 0, 0, 0, 0, 0x00, 0x27, 0x10]
    )
    assert parse_live_workout_telemetry(resumed_payload).status_label == "resumed"

    with pytest.raises(ValueError):
        build_workout_control(9, 7)

    with pytest.raises(ValueError):
        parse_live_workout_telemetry(bytes(10))
