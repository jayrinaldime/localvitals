"""Tests for Epic 25 Story 25.3: adaptive 1m/5m queries, 1s HR window, skin temp & health-coach."""

from __future__ import annotations

import datetime as dt

import pytest

from core.analytics.coach import detect_early_illness_spikes
from core.analytics.skin_temp import compute_skin_temp_baseline
from core.db.repository import WatchRepository
from core.queries.intraday import query_adaptive_intraday, query_hr_1s_window
from core.queries.report import build_health_report
from core.schemas import (
    Activity1mDTO,
    Activity15mDTO,
    DailyReadinessMetricDTO,
    DeviceInfoDTO,
    HeartRate1mDTO,
    HeartRate1sBlockDTO,
    HeartRate5mDTO,
    SkinTemperature1mDTO,
    SleepRespiratoryRateDTO,
    SpO2HourlyDTO,
    SpO2ReadingDTO,
    Stress1mDTO,
    Stress30mDTO,
)

HELIO_MAC = "AA:BB:CC:DD:EE:01"
HK13_MAC = "AA:BB:CC:DD:EE:02"


def _setup_repo() -> tuple[WatchRepository, int]:
    repo = WatchRepository.from_config(db_url="sqlite:///:memory:")
    user = repo.create_user("Athlete", timezone="UTC", is_default=True)
    repo.upsert_device(
        DeviceInfoDTO(device_mac=HELIO_MAC, name="Amazfit Helio Strap"), now_utc=1700000000
    )
    repo.upsert_device(DeviceInfoDTO(device_mac=HK13_MAC, name="HK13_XXXX"), now_utc=1700000000)
    repo.assign_device(HELIO_MAC, user.user_id, priority=100, now_utc=1700000000)
    repo.assign_device(HK13_MAC, user.user_id, priority=110, now_utc=1700000000)
    return repo, user.user_id


def test_adaptive_intraday_hk13_fallback_and_helio_1m_upgrade() -> None:
    repo, uid = _setup_repo()

    # Day 1 (2026-01-10): HK13-only canonical data -> falls back to 5m / 30m / 15m / hourly
    base_d1 = int(dt.datetime(2026, 1, 10, 0, 0, tzinfo=dt.UTC).timestamp())
    repo.upsert_heart_rate_5m(
        [
            HeartRate5mDTO(
                device_mac=HK13_MAC,
                local_date="2026-01-10",
                slot_index=10,
                bucket_ts_utc=base_d1 + 10 * 300,
                tz_offset_min=0,
                bpm=62,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )
    repo.upsert_stress_30m(
        [
            Stress30mDTO(
                device_mac=HK13_MAC,
                local_date="2026-01-10",
                slot_index=2,
                bucket_ts_utc=base_d1 + 2 * 1800,
                tz_offset_min=0,
                stress_value=30,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )
    repo.upsert_activity_15m(
        [
            Activity15mDTO(
                device_mac=HK13_MAC,
                local_date="2026-01-10",
                slot_index=32,
                bucket_ts_utc=base_d1 + 32 * 900,
                tz_offset_min=0,
                steps=250,
                calories=12,
                distance_m=180,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )
    repo.upsert_spo2_hourly(
        [
            SpO2HourlyDTO(
                device_mac=HK13_MAC,
                local_date="2026-01-10",
                hour_index=8,
                bucket_ts_utc=base_d1 + 8 * 3600,
                tz_offset_min=0,
                min_spo2=96,
                max_spo2=99,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )

    with repo.session() as sess:
        d1 = query_adaptive_intraday(sess, "2026-01-10", user_id=uid)
    assert d1["heart_rate"]["resolution"] == "5m"
    assert len(d1["heart_rate"]["points"]) == 1
    assert d1["heart_rate"]["points"][0]["avg_bpm"] == 62
    assert d1["stress"]["resolution"] == "30m"
    assert d1["activity"]["resolution"] == "15m"
    assert d1["spo2"]["resolution"] == "hourly"
    assert d1["skin_temperature"]["points"] == []
    assert d1["respiratory_rate"]["points"] == []

    # Day 2 (2026-01-11): Mixed HK13 + Helio high-res -> serves 1m / 5m high-res series
    base_d2 = int(dt.datetime(2026, 1, 11, 0, 0, tzinfo=dt.UTC).timestamp())
    repo.upsert_heart_rate_5m(
        [
            HeartRate5mDTO(
                device_mac=HK13_MAC,
                local_date="2026-01-11",
                slot_index=0,
                bucket_ts_utc=base_d2,
                tz_offset_min=0,
                bpm=60,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )
    repo.upsert_heart_rate_1m(
        [
            HeartRate1mDTO(
                device_mac=HELIO_MAC,
                local_date="2026-01-11",
                minute_index=1,
                bucket_ts_utc=base_d2 + 60,
                tz_offset_min=0,
                avg_bpm=64,
                min_bpm=60,
                max_bpm=68,
                sample_count=60,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )
    repo.upsert_stress_1m(
        [
            Stress1mDTO(
                device_mac=HELIO_MAC,
                local_date="2026-01-11",
                minute_index=1,
                bucket_ts_utc=base_d2 + 60,
                tz_offset_min=0,
                stress_value=24,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )
    repo.upsert_activity_1m(
        [
            Activity1mDTO(
                device_mac=HELIO_MAC,
                local_date="2026-01-11",
                minute_index=480,
                bucket_ts_utc=base_d2 + 480 * 60,
                tz_offset_min=0,
                steps=95,
                intensity=40,
                category_raw=1,
                wear_state="worn",
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )
    repo.upsert_spo2_readings(
        [
            SpO2ReadingDTO(
                device_mac=HELIO_MAC,
                measured_ts_utc=base_d2 + 300,
                local_date="2026-01-11",
                tz_offset_min=0,
                spo2_pct=98,
                source="allday_5m",
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )
    repo.upsert_skin_temperature_1m(
        [
            SkinTemperature1mDTO(
                device_mac=HELIO_MAC,
                local_date="2026-01-11",
                minute_index=120,
                bucket_ts_utc=base_d2 + 120 * 60,
                tz_offset_min=0,
                temp_c=33.2,
                flags=0,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )
    repo.upsert_sleep_respiratory_rate(
        [
            SleepRespiratoryRateDTO(
                device_mac=HELIO_MAC,
                measured_ts_utc=base_d2 + 7200,
                local_date="2026-01-11",
                tz_offset_min=0,
                breaths_per_min=14.0,
                is_event=False,
                snr=30,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )

    with repo.session() as sess:
        d2 = query_adaptive_intraday(sess, "2026-01-11", user_id=uid)
    assert d2["heart_rate"]["resolution"] == "1m"
    assert d2["heart_rate"]["points"][0]["avg_bpm"] == 64
    assert d2["heart_rate"]["points"][0]["min_bpm"] == 60
    assert d2["heart_rate"]["points"][0]["max_bpm"] == 68
    assert d2["stress"]["resolution"] == "1m"
    assert d2["activity"]["resolution"] == "1m"
    assert d2["spo2"]["resolution"] == "5m"
    assert len(d2["skin_temperature"]["points"]) == 1
    assert len(d2["respiratory_rate"]["points"]) == 1


def test_query_hr_1s_window_unpacks_lossless_blocks() -> None:
    repo, uid = _setup_repo()
    t0 = 1768435200
    blob = bytes([70, 71, 0, 72, 255, 73])
    repo.upsert_heart_rate_1s_blocks(
        [
            HeartRate1sBlockDTO(
                device_mac=HELIO_MAC,
                local_date="2026-01-15",
                slot_index=0,
                start_ts_utc=t0,
                tz_offset_min=0,
                sample_count=len(blob),
                bpm_blob=blob,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )
    with repo.session() as sess:
        pts = query_hr_1s_window(sess, uid, t0 + 1, t0 + 5)
    assert pts == [
        {"ts_utc": t0 + 1, "bpm": 71},
        {"ts_utc": t0 + 3, "bpm": 72},
        {"ts_utc": t0 + 5, "bpm": 73},
    ]


def test_skin_temp_baseline_delta_illness_and_health_report() -> None:
    repo, uid = _setup_repo()
    start = dt.date(2026, 1, 1)

    # 10 baseline days at ~33.0 °C, then 2 elevated days at 33.7 °C (+0.7 °C)
    readiness_dtos: list[DailyReadinessMetricDTO] = []
    hr5m_dtos: list[HeartRate5mDTO] = []
    for i in range(12):
        d = start + dt.timedelta(days=i)
        d_str = d.isoformat()
        temp = 33.0 if i < 10 else 33.7
        ts = int(dt.datetime(d.year, d.month, d.day, 2, 0, tzinfo=dt.UTC).timestamp())
        hr5m_dtos.append(
            HeartRate5mDTO(
                device_mac=HELIO_MAC,
                local_date=d_str,
                slot_index=24,
                bucket_ts_utc=ts,
                tz_offset_min=0,
                bpm=55 if i < 10 else 61,
            )
        )
        readiness_dtos.append(
            DailyReadinessMetricDTO(
                device_mac=HELIO_MAC,
                local_date=d_str,
                resting_hr_bpm=55 if i < 10 else 61,
                pai_score=95.0,
                biocharge_score=78,
                overnight_hrv_rmssd=52.0,
                overnight_hrv_sdnn=68.0,
                osa_odi=1.4,
                osa_score=94,
                avg_skin_temp_c=temp,
                updated_utc=ts,
            )
        )
    repo.upsert_heart_rate_5m(hr5m_dtos, fetched_raw=len(hr5m_dtos), skipped_invalid=0, user_id=uid)
    repo.upsert_daily_readiness_metrics(
        readiness_dtos, fetched_raw=len(readiness_dtos), skipped_invalid=0, user_id=uid
    )
    anchor_str = (start + dt.timedelta(days=11)).isoformat()
    anchor_ts = int(dt.datetime(2026, 1, 12, 3, 0, tzinfo=dt.UTC).timestamp())
    repo.upsert_sleep_respiratory_rate(
        [
            SleepRespiratoryRateDTO(
                device_mac=HELIO_MAC,
                measured_ts_utc=anchor_ts,
                local_date=anchor_str,
                tz_offset_min=0,
                breaths_per_min=15.5,
                is_event=False,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=uid,
    )

    with repo.session() as sess:
        st_info = compute_skin_temp_baseline(sess, uid, anchor_str, window_days=14)
        assert st_info["today_temp_c"] == pytest.approx(33.7)
        assert st_info["baseline_c"] == pytest.approx(33.06, abs=0.05)
        assert st_info["delta_c"] >= 0.5
        assert st_info["elevated_flag"] is True

        illness = detect_early_illness_spikes(sess, uid, days=20, anchor_date=anchor_str)
        assert illness["alert"] is True
        assert illness["baseline"]["skin_temp_baseline_c"] is not None
        assert any(n["skin_temp_spike"] for n in illness["recent_flagged_nights"])

        report = build_health_report(sess, target_date=anchor_str, user_ref=uid)
        wr = report["wearable_readiness"]
        assert wr is not None
        assert wr["skin_temp_delta_c"] >= 0.5
        assert wr["skin_temp_elevated"] is True
        assert wr["pai"] == pytest.approx(95.0)
        assert wr["biocharge"] == 78
        assert wr["overnight_hrv_rmssd"] == pytest.approx(52.0)
        assert wr["overnight_hrv_sdnn"] == pytest.approx(68.0)
        assert wr["osa_summary"] == {"odi": 1.4, "score": 94}
        assert wr["respiratory_rate"]["avg_breaths_per_min"] == pytest.approx(15.5)
