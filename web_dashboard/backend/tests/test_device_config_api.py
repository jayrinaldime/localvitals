"""Tests for GET/PUT/DELETE /api/v1/device/config endpoints."""

from __future__ import annotations

import json

from fastapi.testclient import TestClient

from core.db.models import DesiredDeviceConfig, DeviceConfig
from core.protocol.settings import CONFIG_KEY_HR, CONFIG_KEY_SPO2


def test_get_config_empty_db(empty_client: TestClient) -> None:
    res = empty_client.get("/api/v1/device/config")
    assert res.status_code == 200
    body = res.json()
    assert body["device_mac"] is None
    assert body["overall_status"] == "unconfigured"

    # PUT without a registered device returns 404
    put_res = empty_client.put("/api/v1/device/config", json={"spo2_timed": {"enabled": True}})
    assert put_res.status_code == 404


def test_put_get_status_transitions_and_delete(year_client: TestClient) -> None:
    # Seed actual configs directly via write session so we can test synced/pending/drift
    write_factory = year_client.app.state.write_session_factory  # type: ignore[union-attr]
    mac = "AA:BB:CC:DD:EE:FF"
    with write_factory() as sess:
        sess.merge(
            DeviceConfig(
                device_mac=mac,
                config_key=CONFIG_KEY_HR,
                config_json=json.dumps(
                    {
                        "enabled": True,
                        "interval_min": 10,
                        "low_hr_threshold": 0,
                        "high_hr_threshold": 0,
                        "warning_switch": 0,
                    }
                ),
                raw_hex="",
                updated_utc=1_700_000_000,
            )
        )
        sess.merge(
            DeviceConfig(
                device_mac=mac,
                config_key=CONFIG_KEY_SPO2,
                config_json=json.dumps({"enabled": True}),
                raw_hex="",
                updated_utc=1_700_000_000,
            )
        )
        sess.commit()

    # 1. Initially unconfigured
    res1 = year_client.get("/api/v1/device/config")
    assert res1.status_code == 200
    b1 = res1.json()
    assert b1["device_mac"] == mac
    assert b1["overall_status"] == "unconfigured"
    assert b1["hr_continuous"]["actual"]["interval_min"] == 10

    # 2. Save desired: HR changed to 5m (pending), SpO2 matches actual (synced)
    res2 = year_client.put(
        "/api/v1/device/config",
        json={
            "hr_continuous": {
                "enabled": True,
                "interval_min": 5,
                "low_hr_threshold": 45,
                "high_hr_threshold": 165,
                "warning_switch": 1,
            },
            "spo2_timed": {"enabled": True},
            "stress_continuous": {"enabled": True},
            "hrv_continuous": {"enabled": False},
        },
    )
    assert res2.status_code == 200
    b2 = res2.json()
    assert b2["overall_status"] == "pending"
    assert b2["hr_continuous"]["status"] == "pending"
    assert b2["spo2_timed"]["status"] == "synced"
    assert b2["stress_continuous"]["status"] == "pending"
    assert b2["hrv_continuous"]["status"] == "pending"
    assert b2["pending_count"] == 3

    # 3. Simulate applied_utc >= desired_updated_utc while actual differs -> drift
    with write_factory() as sess:
        row = sess.get(DesiredDeviceConfig, (mac, CONFIG_KEY_HR))
        assert row is not None
        row.applied_utc = row.updated_utc + 60
        sess.commit()

    res3 = year_client.get("/api/v1/device/config")
    assert res3.status_code == 200
    b3 = res3.json()
    assert b3["overall_status"] == "drift"
    assert b3["hr_continuous"]["status"] == "drift"
    assert b3["drift_count"] == 1

    # 4. Clear overrides
    del_res = year_client.delete("/api/v1/device/config")
    assert del_res.status_code == 200
    assert del_res.json() == {"device_mac": mac, "cleared_count": 4}

    res4 = year_client.get("/api/v1/device/config")
    assert res4.status_code == 200
    assert res4.json()["overall_status"] == "unconfigured"


def test_config_validation_errors(year_client: TestClient) -> None:
    # Invalid HR interval (not in 5, 10, 15, 20, 30, 60)
    bad_interval = year_client.put(
        "/api/v1/device/config",
        json={
            "hr_continuous": {
                "enabled": True,
                "interval_min": 7,
                "low_hr_threshold": 0,
                "high_hr_threshold": 0,
                "warning_switch": 0,
            }
        },
    )
    assert bad_interval.status_code == 422

    # Low HR threshold >= High HR threshold
    bad_thresh = year_client.put(
        "/api/v1/device/config",
        json={
            "hr_continuous": {
                "enabled": True,
                "interval_min": 5,
                "low_hr_threshold": 160,
                "high_hr_threshold": 150,
                "warning_switch": 1,
            }
        },
    )
    assert bad_thresh.status_code == 422
