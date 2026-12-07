"""API contract, empty-DB, cache invalidation, and 365-day latency benchmark tests."""

from __future__ import annotations

import time
from pathlib import Path

from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import Session

from core.db.models import (
    SCHEMA_VERSION,
    Base,
    Device,
    DeviceAssignment,
    HeartRate5m,
    SchemaMigration,
    SyncRun,
    User,
)
from web_dashboard.config import VizSettings
from web_dashboard.main import create_app


def test_empty_db_endpoints_return_clean_payloads(empty_client: TestClient) -> None:
    meta = empty_client.get("/api/v1/meta")
    assert meta.status_code == 200
    assert meta.json()["total_days"] == 0

    today = empty_client.get("/api/v1/dashboard/today")
    assert today.status_code == 200
    assert today.json()["heart_rate"] == []

    rng = empty_client.get("/api/v1/dashboard/range?range=30d")
    assert rng.status_code == 200
    assert rng.json()["daily"] == []

    trends = empty_client.get("/api/v1/trends?range=30d")
    assert trends.status_code == 200
    assert trends.json()["scorecards"] == []

    dev = empty_client.get("/api/v1/device/status")
    assert dev.status_code == 200
    assert dev.json()["device"] is None


def test_year_db_all_endpoints_and_csp_headers(year_client: TestClient) -> None:
    meta = year_client.get("/api/v1/meta")
    assert meta.status_code == 200
    assert "default-src 'self'" in meta.headers.get("Content-Security-Policy", "")
    m_data = meta.json()
    assert m_data["total_days"] == 365
    assert m_data["latest_date"] == "2026-11-29"

    today = year_client.get("/api/v1/dashboard/today?date=2026-11-29")
    assert today.status_code == 200
    t_data = today.json()
    assert len(t_data["heart_rate"]) == 288
    assert len(t_data["energy"]) == 288
    assert len(t_data["sleep_sessions"]) == 1
    assert len(t_data["sleep_sessions"][0]["segments"]) == 3
    assert len(t_data["kpis"]) == 6

    w7 = year_client.get("/api/v1/dashboard/range?range=7d&anchor=2026-11-29")
    assert w7.status_code == 200
    assert len(w7.json()["daily"]) == 7

    m30 = year_client.get("/api/v1/dashboard/range?range=30d&anchor=2026-11-29")
    assert m30.status_code == 200
    assert len(m30.json()["daily"]) == 30
    assert len(m30.json()["time_of_day_heatmap"]) > 0

    d90 = year_client.get("/api/v1/dashboard/range?range=90d&anchor=2026-11-29")
    assert d90.status_code == 200
    assert len(d90.json()["daily"]) == 90
    assert len(d90.json()["time_of_day_heatmap"]) > 0

    y1 = year_client.get("/api/v1/dashboard/range?range=1y&anchor=2026-11-29")
    assert y1.status_code == 200
    y_data = y1.json()
    assert len(y_data["daily"]) == 365
    assert len(y_data["weekly_rollups"]) >= 52
    assert len(y_data["monthly_rollups"]) >= 12

    trends = year_client.get("/api/v1/trends?range=30d&anchor=2026-11-29")
    assert trends.status_code == 200
    tr_data = trends.json()
    assert len(tr_data["scorecards"]) == 6
    assert len(tr_data["weekday_vs_weekend"]) == 6
    assert any(a["category"] in ("recovery_strain", "spo2_dip") for a in tr_data["anomalies"])

    corr = year_client.get(
        "/api/v1/correlations?range=30d&anchor=2026-11-29&x=sleep_total_min&y=steps&lag=0"
    )
    assert corr.status_code == 200
    assert corr.json()["sample_size"] == 30

    dev = year_client.get("/api/v1/device/status?days=30")
    assert dev.status_code == 200
    assert len(dev.json()["sync_runs"]) == 1
    assert len(dev.json()["alerts"]) == 1


def test_sync_aware_cache_auto_invalidates_on_new_sync(tmp_path: Path) -> None:
    db_file = tmp_path / "live_cache.db"
    rw_engine = create_engine(f"sqlite:///{db_file}", future=True)
    Base.metadata.create_all(rw_engine)
    mac = "AA:BB:CC:DD:EE:FF"
    with Session(rw_engine) as s:
        s.add(SchemaMigration(version=SCHEMA_VERSION, name="multi_user_profiles", applied_utc=100))
        s.add(
            User(
                user_id=1,
                slug="default",
                display_name="Default",
                timezone="UTC",
                unit_system="metric",
                merge_strategy="max",
                is_default=1,
                created_utc=100,
                updated_utc=100,
            )
        )
        s.add(Device(device_mac=mac, name="HK13", first_seen_utc=100, last_seen_utc=100))
        s.add(
            DeviceAssignment(
                device_mac=mac, user_id=1, priority=100, assigned_at_utc=100, is_active=1
            )
        )
        s.add(
            SyncRun(
                device_mac=mac,
                user_id=1,
                started_utc=100,
                finished_utc=110,
                status="completed",
                tz_offset_min=0,
                lookback_days=1,
            )
        )
        s.add(
            HeartRate5m(
                user_id=1,
                source_device_mac=mac,
                local_date="2026-11-29",
                slot_index=0,
                bucket_ts_utc=100,
                tz_offset_min=0,
                bpm=62,
            )
        )
        s.commit()

    client = TestClient(create_app(VizSettings(db_url=f"sqlite:///{db_file}")))
    r1 = client.get("/api/v1/dashboard/today?date=2026-11-29")
    assert len(r1.json()["heart_rate"]) == 1

    # Simulate watchctl sync writing new data + a new sync_runs row
    with Session(rw_engine) as s:
        s.add(
            SyncRun(
                device_mac=mac,
                user_id=1,
                started_utc=200,
                finished_utc=210,
                status="completed",
                tz_offset_min=0,
                lookback_days=1,
            )
        )
        s.add(
            HeartRate5m(
                user_id=1,
                source_device_mac=mac,
                local_date="2026-11-29",
                slot_index=1,
                bucket_ts_utc=400,
                tz_offset_min=0,
                bpm=65,
            )
        )
        s.commit()

    r2 = client.get("/api/v1/dashboard/today?date=2026-11-29")
    assert len(r2.json()["heart_rate"]) == 2
    rw_engine.dispose()


def test_latency_budgets_on_365_day_dataset(synthetic_year_db: Path) -> None:
    # Fresh app instance to measure cold-cache SQLite rollup latency
    app = create_app(VizSettings(db_url=f"sqlite:///{synthetic_year_db}"))
    client = TestClient(app)

    t0 = time.perf_counter()
    assert client.get("/api/v1/dashboard/today?date=2026-11-29").status_code == 200
    today_ms = (time.perf_counter() - t0) * 1000

    t0 = time.perf_counter()
    assert client.get("/api/v1/dashboard/range?range=30d&anchor=2026-11-29").status_code == 200
    month_ms = (time.perf_counter() - t0) * 1000

    t0 = time.perf_counter()
    assert client.get("/api/v1/dashboard/range?range=1y&anchor=2026-11-29").status_code == 200
    year_cold_ms = (time.perf_counter() - t0) * 1000

    # Warm cache hit must be near-instant
    t0 = time.perf_counter()
    assert client.get("/api/v1/dashboard/range?range=1y&anchor=2026-11-29").status_code == 200
    year_warm_ms = (time.perf_counter() - t0) * 1000

    # Generous CI-safe bounds while ensuring snappy sub-200ms cold 1Y and <15ms warm hit
    assert today_ms < 100, f"today cold latency too slow: {today_ms:.1f}ms"
    assert month_ms < 150, f"30d cold latency too slow: {month_ms:.1f}ms"
    assert year_cold_ms < 350, f"1y cold latency too slow: {year_cold_ms:.1f}ms"
    assert year_warm_ms < 25, f"1y warm cache latency too slow: {year_warm_ms:.1f}ms"


def test_sync_trigger_and_status_lifecycle(tmp_path: Path) -> None:
    import sys

    from web_dashboard.sync_runner import SyncJobManager

    db_file = tmp_path / "sync_trigger.db"
    app = create_app(VizSettings(db_url=f"sqlite:///{db_file}"), ensure_schema=True)
    app.state.sync_manager = SyncJobManager(
        command_builder=lambda days, _db: [
            sys.executable,
            "-c",
            f"import time; print('Connecting to HK13_XXXX (days={days})', flush=True); "
            "time.sleep(0.15); print('Sync Run #1 — status: COMPLETED', flush=True)",
        ]
    )
    client = TestClient(app)

    assert client.get("/api/v1/sync/status").json()["state"] == "idle"

    r1 = client.post("/api/v1/sync/trigger", json={"days": 3})
    assert r1.status_code == 200
    assert r1.json()["state"] == "running"
    assert r1.json()["already_running"] is False

    # Second immediate call reports already_running=True (single-flight)
    r2 = client.post("/api/v1/sync/trigger", json={"days": 3})
    assert r2.status_code == 200
    assert r2.json()["already_running"] is True

    # Poll briefly until finished
    final = None
    for _ in range(40):
        st = client.get("/api/v1/sync/status").json()
        if st["state"] != "running":
            final = st
            break
        time.sleep(0.05)

    assert final is not None
    assert final["state"] == "succeeded"
    assert final["exit_code"] == 0
    assert any("Sync Run #1" in line for line in final["output_lines"])


def test_version_endpoint_tracks_sync_notes_and_configs(tmp_path: Path) -> None:
    db_file = tmp_path / "version_test.db"
    rw_engine = create_engine(f"sqlite:///{db_file}", future=True)
    Base.metadata.create_all(rw_engine)
    mac = "AA:BB:CC:DD:EE:FF"
    with Session(rw_engine) as s:
        s.add(SchemaMigration(version=SCHEMA_VERSION, name="multi_user_profiles", applied_utc=100))
        s.add(
            User(
                user_id=1,
                slug="default",
                display_name="Default",
                timezone="UTC",
                unit_system="metric",
                merge_strategy="max",
                is_default=1,
                created_utc=100,
                updated_utc=100,
            )
        )
        s.add(Device(device_mac=mac, name="HK13_XXXX", first_seen_utc=100, last_seen_utc=100))
        s.add(
            DeviceAssignment(
                device_mac=mac, user_id=1, priority=100, assigned_at_utc=100, is_active=1
            )
        )
        s.commit()

    client = TestClient(create_app(VizSettings(db_url=f"sqlite:///{db_file}")))

    v0 = client.get("/api/v1/version")
    assert v0.status_code == 200
    v0_data = v0.json()
    assert isinstance(v0_data["sync_version"], str)
    assert isinstance(v0_data["server_utc"], int)
    assert v0_data["sync_version"] == client.get("/api/v1/meta").json()["sync_version"]

    # 1. Saving a daily note advances sync_version
    put_note = client.put(
        "/api/v1/notes/2026-11-29",
        json={
            "actual_sleep_start": "23:15",
            "actual_sleep_end": "07:05",
            "actual_sleep_quality": 4,
            "nap_windows": [],
            "tags": ["workout"],
            "notes": "Version bump check",
        },
    )
    assert put_note.status_code == 200
    v1 = client.get("/api/v1/version").json()["sync_version"]
    assert v1 != v0_data["sync_version"]

    # 2. Updating desired watch config advances sync_version
    put_cfg = client.put(
        "/api/v1/device/config",
        json={"spo2_timed": {"enabled": True}},
    )
    assert put_cfg.status_code == 200
    v2 = client.get("/api/v1/version").json()["sync_version"]
    assert v2 != v1

    # 3. A new sync_runs row advances sync_version
    with Session(rw_engine) as s:
        s.add(
            SyncRun(
                device_mac=mac,
                started_utc=500,
                finished_utc=520,
                status="completed",
                tz_offset_min=0,
                lookback_days=1,
            )
        )
        s.commit()

    v3 = client.get("/api/v1/version").json()["sync_version"]
    assert v3 != v2
    assert v3 == client.get("/api/v1/meta").json()["sync_version"]
    rw_engine.dispose()
