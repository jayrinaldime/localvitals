"""Tests for Epic 26: driver-aware device config, sync interval, alarms, and high-res intraday."""

from __future__ import annotations

import json
import time
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from core.ble.zepp.constants import DRIVER_ID_ZEPP_HELIO_STRAP, HELIO_STRAP_CONFIG_SCHEMA
from core.db.connection import build_engine
from core.db.models import (
    Base,
    DailyReadinessMetric,
    Device,
    DeviceAssignment,
    DeviceConfig,
    HeartRate1m,
    HeartRate1sBlock,
    SkinTemperature1m,
    SleepRespiratoryRate,
)
from core.db.repository import WatchRepository
from web_dashboard.config import VizSettings
from web_dashboard.main import create_app

HELIO_MAC = "11:22:33:44:55:66"


@pytest.fixture()
def helio_client(tmp_path: Path) -> tuple[TestClient, int]:
    db_path = tmp_path / "helio_test.db"
    engine = build_engine(db_path=db_path)
    Base.metadata.create_all(engine)
    repo = WatchRepository(engine)
    user = repo.create_user(display_name="Helio Tester", slug="helio-tester", is_default=True)
    now = int(time.time())
    with repo.session() as sess:
        sess.merge(
            Device(
                device_mac=HELIO_MAC,
                name="Amazfit Helio Strap",
                device_type="watch",
                driver_id=DRIVER_ID_ZEPP_HELIO_STRAP,
                config_schema_json=json.dumps(HELIO_STRAP_CONFIG_SCHEMA, sort_keys=True),
                sync_interval_minutes=15,
                is_archived=0,
                first_seen_utc=now,
                last_seen_utc=now,
            )
        )
        sess.add(
            DeviceAssignment(
                device_mac=HELIO_MAC,
                user_id=user.user_id,
                label="Helio Strap",
                priority=1,
                assigned_at_utc=now,
                is_active=1,
            )
        )
        sess.commit()

    app = create_app(VizSettings(db_url=f"sqlite:///{db_path}"))
    return TestClient(app), user.user_id


def test_driver_aware_config_and_sync_interval(helio_client: tuple[TestClient, int]) -> None:
    client, _uid = helio_client
    mac = HELIO_MAC

    devs_res = client.get("/api/v1/devices")
    assert devs_res.status_code == 200
    helio = next(d for d in devs_res.json() if d["device_mac"] == mac)
    assert helio["driver_id"] == DRIVER_ID_ZEPP_HELIO_STRAP
    assert helio["sync_interval_minutes"] == 15
    assert helio["supports_alarms"] is True
    assert helio["config_schema"]["driver_id"] == DRIVER_ID_ZEPP_HELIO_STRAP

    # Update sync interval
    si_res = client.put(
        f"/api/v1/devices/{mac}/sync-interval",
        json={"sync_interval_minutes": 30},
    )
    assert si_res.status_code == 200
    assert si_res.json() == {"device_mac": mac, "sync_interval_minutes": 30}

    # Invalid field key -> 422
    bad_key = client.put(
        f"/api/v1/device/config?device_mac={mac}",
        json={"fields": {"nonexistent_flag": True}},
    )
    assert bad_key.status_code == 422

    # Invalid enum value -> 422
    bad_enum = client.put(
        f"/api/v1/device/config?device_mac={mac}",
        json={"fields": {"hr_continuous": 7}},
    )
    assert bad_enum.status_code == 422

    # Valid dynamic config update (bool + 1s enum 254)
    write_factory = client.app.state.write_session_factory  # type: ignore[union-attr]
    with write_factory() as sess:
        sess.merge(
            DeviceConfig(
                device_mac=mac,
                config_key="spo2_auto",
                config_json=json.dumps({"value": True, "field_id": 49}),
                raw_hex="",
                updated_utc=int(time.time()),
            )
        )
        sess.commit()

    put_res = client.put(
        f"/api/v1/device/config?device_mac={mac}",
        json={"fields": {"hr_continuous": 254, "spo2_auto": True, "external_hr_broadcast": True}},
    )
    assert put_res.status_code == 200
    body = put_res.json()
    assert body["driver_id"] == DRIVER_ID_ZEPP_HELIO_STRAP
    assert body["overall_status"] == "pending"
    assert body["fields"]["hr_continuous"]["status"] == "pending"
    assert body["fields"]["hr_continuous"]["desired"] == 254
    assert body["fields"]["spo2_auto"]["status"] == "synced"
    assert body["fields"]["external_hr_broadcast"]["desired"] is True


def test_device_alarms_crud(helio_client: tuple[TestClient, int]) -> None:
    client, _uid = helio_client
    mac = HELIO_MAC

    # Empty initially
    r0 = client.get(f"/api/v1/devices/{mac}/alarms")
    assert r0.status_code == 200
    assert r0.json() == []

    # Add alarm (auto-allocates slot 0)
    r1 = client.put(
        f"/api/v1/devices/{mac}/alarms",
        json={
            "hour": 6,
            "minute": 45,
            "repeat_mask": 31,
            "enabled": True,
            "snooze": True,
            "title": "Wake up",
        },
    )
    assert r1.status_code == 200
    items = r1.json()
    assert len(items) == 1
    assert items[0]["alarm_slot"] == 0
    assert items[0]["hour"] == 6
    assert items[0]["minute"] == 45
    assert items[0]["title"] == "Wake up"

    # Toggle off
    r2 = client.put(
        f"/api/v1/devices/{mac}/alarms",
        json={
            "alarm_slot": 0,
            "hour": 6,
            "minute": 45,
            "repeat_mask": 31,
            "enabled": False,
            "snooze": True,
            "title": "Wake up",
        },
    )
    assert r2.status_code == 200
    assert r2.json()[0]["enabled"] is False
    assert r2.json()[0]["status"] == "pending"

    # Delete alarm
    r3 = client.delete(f"/api/v1/devices/{mac}/alarms/0")
    assert r3.status_code == 200
    assert r3.json()["deleted"] is True

    r4 = client.get(f"/api/v1/devices/{mac}/alarms")
    assert r4.status_code == 200
    assert r4.json() == []


def test_high_res_today_and_hr_1s_window(helio_client: tuple[TestClient, int]) -> None:
    client, uid = helio_client
    mac = HELIO_MAC
    target_date = "2026-12-20"
    base_ts = 1_766_188_800

    # First verify HK13/empty fallback on another day
    hk_res = client.get("/api/v1/dashboard/today?date=2025-11-10")
    assert hk_res.status_code == 200
    hk_body = hk_res.json()
    assert hk_body["hr_resolution"] == "5m"
    assert hk_body["heart_rate_1m"] == []
    assert hk_body["skin_temperature"] == []
    assert hk_body["respiratory_rate"] == []

    # Seed Helio Strap 1m HR, 1s HR block, skin temp, resp rate, and readiness
    write_factory = client.app.state.write_session_factory  # type: ignore[union-attr]
    blob = bytes([62, 64, 65, 63, 61] + [0] * 295)
    with write_factory() as sess:
        sess.merge(
            HeartRate1m(
                user_id=uid,
                source_device_mac=mac,
                local_date=target_date,
                minute_index=60,
                bucket_ts_utc=base_ts + 3600,
                tz_offset_min=0,
                avg_bpm=63,
                min_bpm=60,
                max_bpm=67,
                sample_count=5,
            )
        )
        sess.merge(
            HeartRate1sBlock(
                user_id=uid,
                source_device_mac=mac,
                local_date=target_date,
                slot_index=12,
                start_ts_utc=base_ts + 3600,
                tz_offset_min=0,
                sample_count=5,
                bpm_blob=blob,
            )
        )
        sess.merge(
            SkinTemperature1m(
                user_id=uid,
                source_device_mac=mac,
                local_date=target_date,
                minute_index=60,
                bucket_ts_utc=base_ts + 3600,
                tz_offset_min=0,
                temp_c=33.85,
                flags=0,
            )
        )
        sess.merge(
            SleepRespiratoryRate(
                user_id=uid,
                source_device_mac=mac,
                local_date=target_date,
                measured_ts_utc=base_ts + 3600,
                tz_offset_min=0,
                breaths_per_min=14.2,
                is_event=0,
                snr=2,
            )
        )
        sess.merge(
            DailyReadinessMetric(
                user_id=uid,
                source_device_mac=mac,
                local_date=target_date,
                resting_hr_bpm=54,
                pai_score=108.5,
                biocharge_score=84,
                avg_skin_temp_c=33.85,
                skin_temp_delta_c=0.35,
                updated_utc=base_ts,
            )
        )
        sess.commit()

    res = client.get(f"/api/v1/dashboard/today?date={target_date}")
    assert res.status_code == 200
    body = res.json()
    assert body["hr_resolution"] == "1m"
    assert len(body["heart_rate_1m"]) == 1
    assert body["heart_rate_1m"][0]["min_bpm"] == 60
    assert body["heart_rate_1m"][0]["max_bpm"] == 67
    assert len(body["skin_temperature"]) == 1
    assert len(body["respiratory_rate"]) == 1
    assert body["daily_readiness"]["pai_score"] == 108.5
    assert body["daily_readiness"]["biocharge_score"] == 84
    kpi_keys = {k["key"] for k in body["kpis"]}
    assert {"pai", "biocharge", "skin_temp_delta"}.issubset(kpi_keys)

    # 1 Hz window unpack
    hz_res = client.get(f"/api/v1/intraday/hr-1s?start_ts={base_ts + 3600}&end_ts={base_ts + 3604}")
    assert hz_res.status_code == 200
    hz_body = hz_res.json()
    assert hz_body["sample_count"] == 5
    assert [s["bpm"] for s in hz_body["samples"]] == [62, 64, 65, 63, 61]

    # Validation errors
    assert (
        client.get(f"/api/v1/intraday/hr-1s?start_ts={base_ts + 100}&end_ts={base_ts}").status_code
        == 422
    )
    assert (
        client.get(
            f"/api/v1/intraday/hr-1s?start_ts={base_ts}&end_ts={base_ts + 90000}"
        ).status_code
        == 422
    )
