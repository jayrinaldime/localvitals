"""Tests for offline-first mobile sync push/pull endpoints, LWW merge, tombstones & telemetry."""

from __future__ import annotations

import datetime as dt
import time
import uuid
from pathlib import Path

from fastapi.testclient import TestClient

from core.db.connection import build_engine
from core.db.repository import WatchRepository
from core.schemas import DeviceInfoDTO
from web_dashboard.config import VizSettings
from web_dashboard.main import create_app


def _make_client(tmp_path: Path) -> tuple[TestClient, WatchRepository]:
    db_path = tmp_path / "mobile_sync.db"
    engine = build_engine(db_path=db_path)
    repo = WatchRepository(engine)
    user = repo.create_user(slug="alice", display_name="Alice", is_default=True)
    repo.upsert_device(DeviceInfoDTO(device_mac="AA:BB:CC:DD:EE:FF", name="HK13_XXXX"))
    repo.assign_device(device_mac="AA:BB:CC:DD:EE:FF", user_id=user.user_id, label="Main Watch")
    app = create_app(
        settings=VizSettings(db_url=f"sqlite:///{db_path}"),
        db_path=db_path,
        ensure_schema=False,
    )
    return TestClient(app), repo


def test_mobile_push_pull_body_and_notes_roundtrip(tmp_path: Path) -> None:
    client, _ = _make_client(tmp_path)
    now = int(time.time())
    w_uuid = str(uuid.uuid4())
    h_uuid = str(uuid.uuid4())
    today = dt.datetime.now(dt.UTC).date().isoformat()

    push_resp = client.post(
        "/api/v1/sync/mobile/push",
        params={"user": "alice"},
        json={
            "client_id": "android-pixel-test",
            "device_label": "Test Phone",
            "app_version": "0.1.0",
            "daily_notes": [
                {
                    "local_date": today,
                    "actual_sleep_start": "23:15",
                    "actual_sleep_end": "07:05",
                    "actual_sleep_quality": 4,
                    "tags_json": '["gym"]',
                    "notes": "Felt strong",
                    "created_utc": now,
                    "updated_utc": now,
                }
            ],
            "body_weight_logs": [
                {
                    "client_uuid": w_uuid,
                    "local_date": today,
                    "measured_ts_utc": now,
                    "weight_kg": 72.4,
                    "body_fat_pct": 16.5,
                    "source": "manual",
                    "notes": "Morning weigh-in",
                    "created_utc": now,
                    "updated_utc": now,
                }
            ],
            "body_height_logs": [
                {
                    "client_uuid": h_uuid,
                    "local_date": today,
                    "measured_ts_utc": now,
                    "height_cm": 176.5,
                    "source": "manual",
                    "notes": "",
                    "created_utc": now,
                    "updated_utc": now,
                }
            ],
            "desired_device_configs": [
                {
                    "device_mac": "AA:BB:CC:DD:EE:FF",
                    "config_key": "hr_continuous",
                    "config_json": '{"enabled": true, "interval_min": 5}',
                    "updated_utc": now,
                },
                # Unassigned watch must be ignored
                {
                    "device_mac": "11:22:33:44:55:66",
                    "config_key": "hr_continuous",
                    "config_json": '{"enabled": false, "interval_min": 30}',
                    "updated_utc": now,
                },
            ],
        },
    )
    assert push_resp.status_code == 200
    body = push_resp.json()
    assert body["accepted_counts"]["daily_notes"] == 1
    assert body["accepted_counts"]["body_weight_logs"] == 1
    assert body["accepted_counts"]["body_height_logs"] == 1
    assert body["accepted_counts"]["desired_device_configs"] == 1
    assert body["conflicts_resolved"] == 0

    # Verify web API sees the pushed entries and synced height_cm
    pull_resp = client.get(
        "/api/v1/sync/mobile/pull",
        params={
            "user": "alice",
            "since_utc": 0,
            "retention_days": 365,
            "client_id": "android-pixel-test",
        },
    )
    assert pull_resp.status_code == 200
    pulled = pull_resp.json()
    assert pulled["profile"]["height_cm"] == 176.5
    assert len(pulled["profile"]["assigned_watches"]) == 1
    assert len(pulled["daily_notes"]) == 1
    assert pulled["daily_notes"][0]["notes"] == "Felt strong"
    assert len(pulled["body_weight_logs"]) == 1
    assert pulled["body_weight_logs"][0]["client_uuid"] == w_uuid
    assert len(pulled["body_height_logs"]) == 1
    assert len(pulled["desired_device_configs"]) == 1

    # Incremental pull with since_utc = now returns zero unchanged items
    inc_resp = client.get(
        "/api/v1/sync/mobile/pull",
        params={"user": "alice", "since_utc": pulled["server_utc"], "retention_days": 30},
    )
    assert inc_resp.status_code == 200
    inc = inc_resp.json()
    assert inc["daily_notes"] == []
    assert inc["body_weight_logs"] == []


def test_daily_note_field_merge_and_tombstone_sync(tmp_path: Path) -> None:
    client, _ = _make_client(tmp_path)
    today = dt.datetime.now(dt.UTC).date().isoformat()

    # 1. Web sets sleep window
    r = client.put(
        f"/api/v1/notes/{today}",
        params={"user": "alice"},
        json={
            "actual_sleep_start": "23:00",
            "actual_sleep_end": "06:45",
            "actual_sleep_quality": 4,
            "tags": [],
            "notes": "",
        },
    )
    assert r.status_code == 200
    web_updated = r.json()["updated_utc"]

    # 2. Phone offline adds tags + notes with older/concurrent timestamp without sleep window
    push = client.post(
        "/api/v1/sync/mobile/push",
        params={"user": "alice"},
        json={
            "client_id": "android-merge-test",
            "daily_notes": [
                {
                    "local_date": today,
                    "actual_sleep_start": None,
                    "actual_sleep_end": None,
                    "actual_sleep_quality": None,
                    "tags_json": '["coffee","travel"]',
                    "notes": "Logged from phone offline",
                    "created_utc": web_updated - 10,
                    "updated_utc": web_updated - 10,
                }
            ],
        },
    )
    assert push.status_code == 200

    # Both sleep window (from web) and tags/notes (from phone) must be preserved
    note_get = client.get(f"/api/v1/notes/{today}", params={"user": "alice"}).json()
    assert note_get["actual_sleep_start"] == "23:00"
    assert note_get["actual_sleep_end"] == "06:45"
    assert note_get["tags"] == ["coffee", "travel"]
    assert note_get["notes"] == "Logged from phone offline"

    # 3. Web deletes note -> soft tombstone propagates to mobile pull
    del_resp = client.delete(f"/api/v1/notes/{today}", params={"user": "alice"})
    assert del_resp.status_code == 200
    assert del_resp.json()["deleted"] is True

    # Web GET now sees empty/non-existent note
    after_del = client.get(f"/api/v1/notes/{today}", params={"user": "alice"}).json()
    assert after_del["exists"] is False

    # Mobile pull receives tombstone with deleted_utc set
    pull = client.get(
        "/api/v1/sync/mobile/pull",
        params={"user": "alice", "since_utc": 0, "retention_days": 30},
    ).json()
    assert len(pull["daily_notes"]) == 1
    assert pull["daily_notes"][0]["deleted_utc"] is not None


def test_mobile_telemetry_push_recomputes_energy_score(tmp_path: Path) -> None:
    client, _ = _make_client(tmp_path)
    today = dt.datetime.now(dt.UTC).date().isoformat()
    now = int(time.time())

    push = client.post(
        "/api/v1/sync/mobile/push",
        params={"user": "alice"},
        json={
            "client_id": "android-ble-test",
            "telemetry": {
                "source_device_mac": "AA:BB:CC:DD:EE:FF",
                "tz_offset_min": 540,
                "heart_rate_5m": [
                    {
                        "device_mac": "AA:BB:CC:DD:EE:FF",
                        "local_date": today,
                        "slot_index": 100,
                        "bucket_ts_utc": now - 600,
                        "tz_offset_min": 540,
                        "bpm": 62,
                    },
                    {
                        "device_mac": "AA:BB:CC:DD:EE:FF",
                        "local_date": today,
                        "slot_index": 101,
                        "bucket_ts_utc": now - 300,
                        "tz_offset_min": 540,
                        "bpm": 68,
                    },
                ],
                "battery_readings": [
                    {
                        "device_mac": "AA:BB:CC:DD:EE:FF",
                        "recorded_ts_utc": now,
                        "level_pct": 84,
                        "is_charging": False,
                        "source": "poll",
                    },
                ],
                "device_configs": [
                    {
                        "device_mac": "AA:BB:CC:DD:EE:FF",
                        "config_key": "hr_continuous",
                        "config_json": '{"enabled": true, "interval_min": 5}',
                        "raw_hex": "16020105",
                        "updated_utc": now,
                    }
                ],
            },
        },
    )
    assert push.status_code == 200
    res = push.json()
    assert res["accepted_counts"]["telemetry_rows"] >= 4
    assert today in res["energy_dates_recomputed"]

    pull = client.get(
        "/api/v1/sync/mobile/pull",
        params={"user": "alice", "since_utc": 0, "retention_days": 30},
    ).json()
    assert len(pull["heart_rate_5m"]) == 2
    assert len(pull["battery_readings"]) == 1
    assert len(pull["device_configs"]) == 1
    assert pull["device_configs"][0]["config_key"] == "hr_continuous"
    assert len(pull["energy_scores_5m"]) > 0
    assert pull["has_more"] is False
    assert pull["next_cursor"] is None


def test_mobile_pull_pagination_and_user_summary_fields(tmp_path: Path) -> None:
    client, _ = _make_client(tmp_path)

    # /api/v1/users includes primary_watch_name for onboarding cards
    users_resp = client.get("/api/v1/users")
    assert users_resp.status_code == 200
    users = users_resp.json()
    assert len(users) == 1
    assert users[0]["primary_watch_name"] == "Main Watch"
    assert "last_sync_utc" in users[0]

    # Paginated pull over 60 days with page_days=30 returns 2 pages
    page1 = client.get(
        "/api/v1/sync/mobile/pull",
        params={"user": "alice", "since_utc": 0, "retention_days": 60, "page_days": 30},
    ).json()
    assert page1["has_more"] is True
    assert page1["next_cursor"] is not None
    assert "avatar_updated_utc" in page1["profile"]

    page2 = client.get(
        "/api/v1/sync/mobile/pull",
        params={
            "user": "alice",
            "since_utc": 0,
            "retention_days": 60,
            "page_days": 30,
            "cursor": page1["next_cursor"],
        },
    ).json()
    assert page2["has_more"] is False
    assert page2["next_cursor"] is None
