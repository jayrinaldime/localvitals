"""API tests for /api/v1/scales, range-aware /api/v1/body/summary, and birth_date profiles."""

from __future__ import annotations

from pathlib import Path
from unittest.mock import AsyncMock, patch

from starlette.testclient import TestClient

from core.ble.scales.base import (
    ScaleDeviceInfo,
    ScaleIndexBlock,
    ScaleInspectResult,
    ScaleRecord,
    ScaleSyncResult,
)
from web_dashboard.main import create_app

DUMMY_SCALE_MAC = "AA:BB:CC:DD:EE:FF"


def test_scales_api_lifecycle_and_body_range_stats(tmp_path: Path) -> None:
    app = create_app(db_path=tmp_path / "scales_api.db", ensure_schema=True)
    app.state.repo.create_user("Default User", "default", is_default=True)
    client = TestClient(app)

    users = client.get("/api/v1/users").json()
    uid = users[0]["user_id"]
    u_res = client.put(
        f"/api/v1/users/{uid}",
        json={"birth_date": "1994-06-15", "sex": "male", "height_cm": 176.0},
    )
    assert u_res.status_code == 200
    assert u_res.json()["birth_date"] == "1994-06-15"
    assert u_res.json()["birth_year"] == 1994

    # Scan mocked scale
    with patch(
        "web_dashboard.routers.scales._ble_scan_scales",
        new=AsyncMock(
            return_value=[
                {
                    "mac": DUMMY_SCALE_MAC,
                    "name": "BLESmart_0001",
                    "rssi": -60,
                    "driver_id": "omron_krd703t_wlp",
                    "display_name": "Omron KRD-703T / HBF-702T",
                }
            ]
        ),
    ):
        scan_res = client.post("/api/v1/scales/scan", json={"timeout_sec": 5.0})
    assert scan_res.status_code == 200
    assert scan_res.json()["items"][0]["mac"] == DUMMY_SCALE_MAC

    # Pair mocked scale
    with patch("web_dashboard.routers.scales._ble_pair_scale", new=AsyncMock(return_value=None)):
        pair_res = client.post(
            "/api/v1/scales/pair",
            json={"mac": DUMMY_SCALE_MAC, "name": "BLESmart_0001"},
        )
    assert pair_res.status_code == 201
    assert pair_res.json()["device_mac"] == DUMMY_SCALE_MAC

    # Update rate-limit settings
    set_res = client.patch(
        f"/api/v1/scales/{DUMMY_SCALE_MAC}/settings",
        json={
            "sync_interval_minutes": 30,
            "post_data_cooldown_minutes": 480,
            "max_daily_attempts": 6,
        },
    )
    assert set_res.status_code == 200
    assert set_res.json()["settings"]["post_data_cooldown_minutes"] == 480

    # Map slot 1 to user
    slot_res = client.put(
        f"/api/v1/scales/{DUMMY_SCALE_MAC}/slots",
        json={"slots": [{"slot_index": 1, "user_id": uid, "ignore_before_date": "2025-11-01"}]},
    )
    assert slot_res.status_code == 200
    assert slot_res.json()["slots"][0]["user_id"] == uid
    assert slot_res.json()["slots"][0]["profile_sync_status"] == "pending_scale_push"

    # Sync mocked scale (2 records)
    fake_sync = ScaleSyncResult(
        device_mac=DUMMY_SCALE_MAC,
        driver_id="omron_krd703t_wlp",
        battery_pct=93,
        device_info=ScaleDeviceInfo(model_number="KRD-703T"),
        records=[
            ScaleRecord(
                slot_index=1,
                measured_ts_utc=1_764_547_200,
                measured_at_iso="2025-12-01 00:00:00",
                weight_kg=74.0,
                bmi=23.9,
                body_fat_pct=19.5,
                skeletal_muscle_pct=37.5,
                visceral_fat_level=7.0,
                bmr_kcal=1660,
                body_age_years=31,
                raw_payload_hex="00" * 48,
            ),
            ScaleRecord(
                slot_index=1,
                measured_ts_utc=1_765_411_200,
                measured_at_iso="2025-12-11 00:00:00",
                weight_kg=72.5,
                bmi=23.4,
                body_fat_pct=18.2,
                skeletal_muscle_pct=38.4,
                visceral_fat_level=6.5,
                bmr_kcal=1645,
                body_age_years=30,
                raw_payload_hex="00" * 48,
            ),
        ],
    )
    with patch(
        "web_dashboard.routers.scales._ble_sync_scale", new=AsyncMock(return_value=fake_sync)
    ):
        sync_res = client.post(f"/api/v1/scales/{DUMMY_SCALE_MAC}/sync")
    assert sync_res.status_code == 200
    assert sync_res.json()["battery_pct"] == 93
    assert sync_res.json()["stats"]["inserted"] == 2

    # Manual weight entry with BMI only (body_fat_pct ignored)
    man_res = client.post(
        "/api/v1/body/weight",
        json={
            "local_date": "2025-12-12",
            "weight_kg": 72.2,
            "bmi": 23.3,
            "body_fat_pct": 25.0,
            "notes": "manual",
        },
    )
    assert man_res.status_code == 201
    assert man_res.json()["bmi"] == 23.3
    assert man_res.json()["body_fat_pct"] is None
    assert man_res.json()["composition"] is None

    # Range-aware body summary
    sum_res = client.get("/api/v1/body/summary?range=30d")
    assert sum_res.status_code == 200
    data = sum_res.json()
    assert data["weight_stats"]["count"] == 3
    assert data["period_deltas"]["weight_delta_kg"] == round(72.2 - 74.0, 2)
    assert data["latest_weight"]["source"] == "manual"
    assert data["latest_scale_entry"]["source"] == "ble_scale"
    assert data["composition"] is not None
    assert len(data["composition_trend"]) == 2

    # Independent per-profile units via PATCH /api/v1/users/{user_id}
    patch_res = client.patch(
        f"/api/v1/users/{uid}",
        json={"weight_unit": "lb", "height_unit": "cm", "tape_unit": "in"},
    )
    assert patch_res.status_code == 200
    assert patch_res.json()["weight_unit"] == "lb"
    assert patch_res.json()["height_unit"] == "cm"
    assert patch_res.json()["tape_unit"] == "in"

    # GET /api/v1/scales exposes last_sync_utc, attempts_today, cooldown_until_utc
    scales_list = client.get("/api/v1/scales")
    assert scales_list.status_code == 200
    scale_obj = scales_list.json()["scales"][0]
    assert "last_sync_utc" in scale_obj
    assert "attempts_today" in scale_obj
    assert "cooldown_until_utc" in scale_obj

    # Mobile pull includes new scale fields and independent profile units
    pull_res = client.get("/api/v1/sync/mobile/pull?since_utc=0")
    assert pull_res.status_code == 200
    scale_pulls = [w for w in pull_res.json()["body_weight_logs"] if w["source"] == "ble_scale"]
    assert len(scale_pulls) == 2
    assert scale_pulls[0]["composition"]["bmr_kcal"] in (1645, 1660)
    assert pull_res.json()["profile"]["birth_date"] == "1994-06-15"
    assert pull_res.json()["profile"]["weight_unit"] == "lb"
    assert pull_res.json()["profile"]["height_unit"] == "cm"
    assert pull_res.json()["profile"]["tape_unit"] == "in"

    # Inspect mocked scale
    fake_insp = ScaleInspectResult(
        device_mac=DUMMY_SCALE_MAC,
        driver_id="omron_krd703t_wlp",
        services=["0000181d-0000-1000-8000-00805f9b34fb"],
        battery_pct=93,
        unlock_ok=True,
        index_block=ScaleIndexBlock(
            write_pointers=[2, 0, 0, 0], unread_counts=[0, 0, 0, 0], raw_hex="0200000000000000"
        ),
    )
    with patch(
        "web_dashboard.routers.scales._ble_inspect_scale", new=AsyncMock(return_value=fake_insp)
    ):
        insp_res = client.get(f"/api/v1/scales/{DUMMY_SCALE_MAC}/inspect")
    assert insp_res.status_code == 200
    assert insp_res.json()["unlock_ok"] is True
