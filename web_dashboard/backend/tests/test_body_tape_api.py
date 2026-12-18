"""Tests for /api/v1/body/measurements CRUD, custom parts, presets, and summary."""

from __future__ import annotations

from fastapi.testclient import TestClient


def test_body_tape_crud_custom_parts_and_presets(year_client: TestClient) -> None:
    # Empty initial
    s0 = year_client.get("/api/v1/body/measurements/summary?range=30d")
    assert s0.status_code == 200
    assert s0.json()["session_count"] == 0

    # Set custom_1 label
    cp = year_client.put(
        "/api/v1/body/measurements/custom-parts/custom_1",
        json={"label": "L Forearm"},
    )
    assert cp.status_code == 200
    assert cp.json()["label"] == "L Forearm"

    # Create preset
    pr = year_client.post(
        "/api/v1/body/measurements/presets",
        json={
            "name": "Arm Day",
            "part_keys": ["left_arm", "right_arm", "custom_1"],
            "sort_order": 1,
        },
    )
    assert pr.status_code == 201
    preset_id = pr.json()["preset_id"]

    # Create two sessions
    c1 = year_client.post(
        "/api/v1/body/measurements",
        json={
            "local_date": "2026-11-01",
            "source": "ble_tape_measure",
            "notes": "Baseline",
            "parts": {
                "neck": 38.0,
                "waist": 88.0,
                "hip": 98.0,
                "left_arm": 34.0,
                "right_arm": 34.5,
            },
        },
    )
    assert c1.status_code == 201
    sid1 = c1.json()["session_id"]

    c2 = year_client.post(
        "/api/v1/body/measurements",
        json={
            "local_date": "2026-11-20",
            "source": "ble_tape_measure",
            "parts": {
                "neck": 38.0,
                "waist": 84.5,
                "hip": 96.5,
                "left_arm": 34.5,
                "right_arm": 35.0,
            },
        },
    )
    assert c2.status_code == 201
    sid2 = c2.json()["session_id"]

    # Patch session 2
    p2 = year_client.patch(
        f"/api/v1/body/measurements/{sid2}",
        json={"notes": "After cut", "parts": {"custom_1": 29.0}},
    )
    assert p2.status_code == 200
    assert p2.json()["notes"] == "After cut"
    assert p2.json()["parts"]["custom_1"] == 29.0

    # Summary checks
    summary = year_client.get("/api/v1/body/measurements/summary?range=30d")
    assert summary.status_code == 200
    data = summary.json()
    assert data["session_count"] == 2
    assert data["latest_parts"]["waist"]["latest_cm"] == 84.5
    assert data["latest_parts"]["waist"]["delta_cm"] == -3.5
    assert data["latest_parts"]["custom_1"]["label"] == "L Forearm"
    assert data["ratios"]["whr"] == 0.88
    assert data["biggest_impact"][0]["part_key"] == "waist"
    assert len(data["presets"]) == 1

    # Delete session 1, custom_1, and preset
    d1 = year_client.delete(f"/api/v1/body/measurements/{sid1}")
    assert d1.status_code == 200 and d1.json()["deleted"] is True

    d_cp = year_client.delete("/api/v1/body/measurements/custom-parts/custom_1")
    assert d_cp.status_code == 200 and d_cp.json()["deleted"] is True

    d_pr = year_client.delete(f"/api/v1/body/measurements/presets/{preset_id}")
    assert d_pr.status_code == 200 and d_pr.json()["deleted"] is True

    listed = year_client.get("/api/v1/body/measurements")
    assert listed.status_code == 200
    assert listed.json()["total"] == 1
