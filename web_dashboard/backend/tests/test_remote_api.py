"""Tests for /api/v1/health-report, /api/v1/device/find, and optional WATCH_API_TOKEN auth."""

from __future__ import annotations

from pathlib import Path

from fastapi.testclient import TestClient

from core.queries.schemas import DeviceActionResponse
from web_dashboard.config import VizSettings
from web_dashboard.main import create_app


def test_health_report_full_payload_and_notes_integration(synthetic_year_db: Path) -> None:
    app = create_app(VizSettings(db_url=f"sqlite:///{synthetic_year_db}"))
    client = TestClient(app)

    # Seed a daily note and a desired config so health-report includes both
    note_resp = client.put(
        "/api/v1/notes/2026-11-29",
        json={
            "actual_sleep_start": "23:15",
            "actual_sleep_end": "07:05",
            "actual_sleep_quality": 4,
            "tags": ["gym", "recovery"],
            "notes": "Felt well rested after strength session",
        },
    )
    assert note_resp.status_code == 200

    cfg_resp = client.put(
        "/api/v1/device/config",
        json={"spo2_timed": {"enabled": True}},
    )
    assert cfg_resp.status_code == 200

    resp = client.get("/api/v1/health-report?range=30d&date=2026-11-29&step_goal=8000")
    assert resp.status_code == 200
    data = resp.json()

    assert data["meta"]["device"]["device_mac"] == "AA:BB:CC:DD:EE:FF"
    assert data["meta"]["total_days"] == 365
    assert data["today"]["date"] == "2026-11-29"
    assert data["today"]["wear_coverage_pct"] == 100.0
    assert len(data["today"]["kpis"]) >= 5
    assert data["today"]["daily_note"]["actual_sleep_start"] == "23:15"
    assert data["today"]["daily_note"]["tags"] == ["gym", "recovery"]

    assert data["trends"]["range"] == "30d"
    assert data["trends"]["complete_days_in_window"] == 30
    assert data["trends"]["baselines_30d"]["resting_hr"] is not None
    assert len(data["trends"]["scorecards"]) > 0
    assert len(data["trends"]["correlations"]) == 4
    assert len(data["trends"]["recent_notes"]) >= 1

    # Device configs are parsed dicts (not raw JSON strings) and config_status is present
    configs = data["device_health"]["configs"]
    assert len(configs) >= 1
    assert isinstance(configs[0]["config"], dict)
    assert configs[0]["key"] == "hr_continuous"
    assert data["device_health"]["config_status"]["spo2_timed"]["desired"]["enabled"] is True

    # Clean up mutations on session-scoped DB fixture
    client.delete("/api/v1/notes/2026-11-29")
    client.delete("/api/v1/device/config")


def test_health_report_empty_db_and_invalid_date(empty_client: TestClient) -> None:
    resp = empty_client.get("/api/v1/health-report")
    assert resp.status_code == 200
    data = resp.json()
    assert data["meta"]["device"] is None
    assert "error" in data

    bad = empty_client.get("/api/v1/health-report?date=not-a-date")
    assert bad.status_code == 422


def test_device_find_endpoint_with_stub_runner(empty_client: TestClient) -> None:
    calls: list[str] = []

    def fake_runner(action: str) -> DeviceActionResponse:
        calls.append(action)
        return DeviceActionResponse(
            action=action,
            ok=True,
            message="Watch vibrated successfully.",
            exit_code=0,
            output_lines=["Connecting...", "Sent 0x50 Find Device"],
        )

    empty_client.app.state.device_action_runner = fake_runner  # type: ignore[union-attr]
    resp = empty_client.post("/api/v1/device/find")
    assert resp.status_code == 200
    payload = resp.json()
    assert calls == ["find"]
    assert payload["ok"] is True
    assert payload["action"] == "find"
    assert payload["exit_code"] == 0


def test_optional_bearer_api_token_auth(tmp_path: Path) -> None:
    db_file = tmp_path / "auth_test.db"
    secret = "test-secret-token-12345"  # noqa: S105
    app = create_app(
        VizSettings(db_url=f"sqlite:///{db_file}", api_token=secret),
        ensure_schema=True,
    )
    app.state.device_action_runner = lambda action: DeviceActionResponse(
        action=action, ok=True, message="ok"
    )
    client = TestClient(app)

    # Missing or invalid token -> 401 on /api/v1/*
    r_missing = client.get("/api/v1/health-report")
    assert r_missing.status_code == 401
    assert r_missing.headers.get("www-authenticate") == "Bearer"

    r_wrong = client.get("/api/v1/meta", headers={"Authorization": "Bearer wrong-token"})
    assert r_wrong.status_code == 401

    r_scheme = client.post("/api/v1/device/find", headers={"Authorization": f"Basic {secret}"})
    assert r_scheme.status_code == 401

    # Valid Bearer token -> 200
    auth_headers = {"Authorization": f"Bearer {secret}"}
    assert client.get("/api/v1/meta", headers=auth_headers).status_code == 200
    assert client.get("/api/v1/health-report", headers=auth_headers).status_code == 200
    assert client.post("/api/v1/device/find", headers=auth_headers).status_code == 200
