"""Tests for multi-user profiles, WebP avatars, multi-watch APIs, and cache isolation."""

from __future__ import annotations

import io
from pathlib import Path

from fastapi.testclient import TestClient
from PIL import Image

from core.ble.discovery import DiscoveredWatch
from core.ble.operations import HistoryProbeResult
from core.schemas import HeartRate5mDTO
from web_dashboard.config import VizSettings
from web_dashboard.main import create_app


class _FakeBleService:
    """Deterministic stub for BleOperationService in API tests."""

    def __init__(self, *, reset_ok: bool = True, prior_days: int = 0) -> None:
        self.reset_ok = reset_ok
        self.prior_days = prior_days
        self.reset_calls: list[str] = []

    async def scan(self, timeout: float = 8.0) -> list[DiscoveredWatch]:
        return [
            DiscoveredWatch(
                device_mac="AA:BB:CC:DD:EE:01",
                os_address="00000000-0000-0000-0000-000000000001",
                name="HK13_XXXX",
                rssi=-58,
                is_likely_watch=True,
            ),
            DiscoveredWatch(
                device_mac="AA:BB:CC:DD:EE:02",
                os_address="00000000-0000-0000-0000-000000000002",
                name="HK13_YYYY",
                rssi=-72,
                is_likely_watch=True,
            ),
        ]

    async def probe_history(
        self,
        device_mac: str,
        *,
        device_name: str | None = None,
        os_address: str | None = None,
        driver_id: str | None = None,
    ) -> HistoryProbeResult:
        return HistoryProbeResult(
            device_mac=device_mac,
            reachable=True,
            has_prior_data=self.prior_days > 1,
            days_detected=self.prior_days,
            earliest_date="2026-11-25" if self.prior_days > 1 else "2026-12-03",
        )

    async def factory_reset(
        self,
        device_mac: str,
        *,
        device_name: str | None = None,
        os_address: str | None = None,
    ) -> tuple[bool, str | None]:
        self.reset_calls.append(device_mac)
        if self.reset_ok:
            return True, None
        return False, "Watch out of BLE range"


def _make_jpeg_with_exif() -> bytes:
    img = Image.new("RGB", (600, 400), color=(40, 120, 200))
    exif = img.getexif()
    exif[0x010F] = "TestCameraMake"
    buf = io.BytesIO()
    img.save(buf, format="JPEG", exif=exif)
    return buf.getvalue()


def test_profile_crud_avatar_webp_and_delete_promotion(tmp_path: Path) -> None:
    db_file = tmp_path / "users_api.db"
    app = create_app(
        VizSettings(db_url=f"sqlite:///{db_file}"), db_path=db_file, ensure_schema=True
    )
    client = TestClient(app)

    # Brand-new empty DB -> 0 users
    meta0 = client.get("/api/v1/meta").json()
    assert meta0["users_count"] == 0
    assert meta0["active_user"] is None

    # Create first user -> automatically default
    u1 = client.post(
        "/api/v1/users",
        json={"display_name": "Alex", "timezone": "Asia/Tokyo", "unit_system": "metric"},
    )
    assert u1.status_code == 201
    u1_data = u1.json()
    assert u1_data["slug"] == "alex"
    assert u1_data["is_default"] is True
    assert u1_data["merge_strategy"] == "max"

    # Duplicate slug -> 409
    dup = client.post("/api/v1/users", json={"display_name": "Alex", "slug": "alex"})
    assert dup.status_code == 409

    # Create second user
    u2 = client.post("/api/v1/users", json={"display_name": "Sam", "merge_strategy": "priority"})
    assert u2.status_code == 201
    u2_id = u2.json()["user_id"]
    assert u2.json()["is_default"] is False

    # Upload avatar (600x400 JPEG with EXIF) -> cropped 256x256 WebP with EXIF stripped
    av_res = client.put(
        f"/api/v1/users/{u1_data['user_id']}/avatar",
        files={"file": ("photo.jpg", _make_jpeg_with_exif(), "image/jpeg")},
    )
    assert av_res.status_code == 200
    av_url = av_res.json()["avatar_url"]
    assert av_url is not None and av_url.startswith(f"/api/v1/users/{u1_data['user_id']}/avatar?v=")

    get_av = client.get(av_url)
    assert get_av.status_code == 200
    assert get_av.headers["content-type"] == "image/webp"
    with Image.open(io.BytesIO(get_av.content)) as saved_img:
        assert saved_img.size == (256, 256)
        assert len(saved_img.getexif()) == 0

    # Delete user 1 -> removes avatar file and promotes user 2 to default
    del_res = client.delete(f"/api/v1/users/{u1_data['user_id']}")
    assert del_res.status_code == 200
    assert del_res.json()["deleted"] is True
    assert del_res.json()["next_default_user_id"] == u2_id
    assert not (tmp_path / "avatars" / f"user_{u1_data['user_id']}.webp").exists()


def test_multi_watch_ble_scan_probe_assign_unassign_and_cache_isolation(tmp_path: Path) -> None:
    db_file = tmp_path / "devices_api.db"
    app = create_app(
        VizSettings(db_url=f"sqlite:///{db_file}"), db_path=db_file, ensure_schema=True
    )
    fake_ble = _FakeBleService(reset_ok=False, prior_days=4)
    app.state.ble_service = fake_ble
    client = TestClient(app)

    u1_id = client.post("/api/v1/users", json={"display_name": "Alex"}).json()["user_id"]
    u2_id = client.post("/api/v1/users", json={"display_name": "Sam"}).json()["user_id"]

    # BLE scan returns nearby devices
    scan_res = client.post("/api/v1/ble/scan")
    assert scan_res.status_code == 200
    assert len(scan_res.json()["devices"]) == 2

    # BLE probe detects > 1 day prior data
    probe_res = client.post("/api/v1/ble/probe", json={"device_mac": "AA:BB:CC:DD:EE:01"})
    assert probe_res.status_code == 200
    assert probe_res.json()["has_prior_data"] is True
    assert probe_res.json()["days_detected"] == 4

    # Assign watch to Alex
    assign_res = client.post(
        f"/api/v1/users/{u1_id}/devices",
        json={"device_mac": "AA:BB:CC:DD:EE:01", "device_name": "HK13_XXXX", "label": "Primary"},
    )
    assert assign_res.status_code == 201

    # BLE scan now shows owner = Alex
    scan2 = client.post("/api/v1/ble/scan").json()["devices"]
    w1 = next(d for d in scan2 if d["device_mac"] == "AA:BB:CC:DD:EE:01")
    assert w1["assigned_to_user_id"] == u1_id
    assert w1["assigned_to_display_name"] == "Alex"

    # Assigning same watch to Sam is blocked (409)
    conflict = client.post(
        f"/api/v1/users/{u2_id}/devices",
        json={"device_mac": "AA:BB:CC:DD:EE:01"},
    )
    assert conflict.status_code == 409

    # Seed distinct HR for Alex and Sam and verify cache isolation across ?user=
    repo = app.state.repo
    repo.upsert_heart_rate_5m(
        [
            HeartRate5mDTO(
                device_mac="AA:BB:CC:DD:EE:01",
                local_date="2026-12-03",
                slot_index=10,
                bucket_ts_utc=1_764_720_000,
                tz_offset_min=0,
                bpm=62,
            )
        ],
        fetched_raw=1,
        skipped_invalid=0,
        user_id=u1_id,
    )
    t_alex = client.get(f"/api/v1/dashboard/today?date=2026-12-03&user={u1_id}").json()
    t_sam = client.get(f"/api/v1/dashboard/today?date=2026-12-03&user={u2_id}").json()
    assert len(t_alex["heart_rate"]) == 1 and t_alex["heart_rate"][0]["bpm"] == 62
    assert t_sam["heart_rate"] == []

    # Unassign when watch is unreachable over BLE -> requires_force_confirm=True, still assigned
    rm1 = client.request(
        "DELETE",
        f"/api/v1/users/{u1_id}/devices/AA:BB:CC:DD:EE:01",
        json={"force_without_reset": False},
    )
    assert rm1.status_code == 200
    assert rm1.json()["unassigned"] is False
    assert rm1.json()["requires_force_confirm"] is True

    # Confirm force_without_reset=True -> unlinked, Alex's HR history preserved
    rm2 = client.request(
        "DELETE",
        f"/api/v1/users/{u1_id}/devices/AA:BB:CC:DD:EE:01",
        json={"force_without_reset": True},
    )
    assert rm2.status_code == 200
    assert rm2.json()["unassigned"] is True
    assert client.get(f"/api/v1/users/{u1_id}/devices").json() == []
    t_alex_after = client.get(f"/api/v1/dashboard/today?date=2026-12-03&user={u1_id}").json()
    assert len(t_alex_after["heart_rate"]) == 1
