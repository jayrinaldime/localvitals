"""API and skill CLI tests for Phase 2 coach analytics and interventions."""

from __future__ import annotations

import importlib.util
from pathlib import Path

from fastapi.testclient import TestClient


def test_coach_analytics_and_interventions_api(year_client: TestClient) -> None:
    r_ready = year_client.get("/api/v1/analytics/readiness")
    assert r_ready.status_code == 200
    assert "modules" in r_ready.json()
    assert "biweekly_review" in r_ready.json()["modules"]

    r_coach = year_client.get("/api/v1/analytics/coach?modules=late_meal,illness&days=30")
    assert r_coach.status_code == 200
    body = r_coach.json()
    assert "late_meal" in body["modules"]
    assert "illness" in body["modules"]

    r_report = year_client.get("/api/v1/health-report?range=30d")
    assert r_report.status_code == 200
    assert "readiness" in r_report.json()

    # Interventions CRUD
    r_create = year_client.post(
        "/api/v1/interventions",
        json={
            "domain": "workout",
            "title": "Add 1 deload week",
            "change_summary": "Reduce sets by 40%",
            "hypothesis": "Restore HRV",
            "evaluation_days": 7,
        },
    )
    assert r_create.status_code == 201
    iv_id = r_create.json()["intervention_id"]

    r_list = year_client.get("/api/v1/interventions?status=active")
    assert r_list.status_code == 200
    assert r_list.json()["count"] == 1

    r_eval = year_client.put(
        f"/api/v1/interventions/{iv_id}",
        json={"status": "evaluated_worked", "outcome_value": 58.0, "outcome_notes": "Recovered"},
    )
    assert r_eval.status_code == 200
    assert r_eval.json()["status"] == "evaluated_worked"

    r_del = year_client.delete(f"/api/v1/interventions/{iv_id}")
    assert r_del.status_code == 200
    assert r_del.json()["deleted"] is True


def test_health_coach_skill_cli_parses_new_commands() -> None:
    skill_path = (
        Path(__file__).resolve().parents[3] / "skills" / "health-coach" / "scripts" / "watch_api.py"
    )
    spec = importlib.util.spec_from_file_location("health_coach_watch_api", skill_path)
    assert spec and spec.loader
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)

    parser = mod.build_parser()
    args_ready = parser.parse_args(["analytics", "readiness"])
    assert args_ready.command == "analytics"
    assert args_ready.analytics_cmd == "readiness"

    args_coach = parser.parse_args(["analytics", "coach", "--modules", "illness", "--days", "30"])
    assert args_coach.analytics_cmd == "coach"
    assert args_coach.modules == "illness"

    args_iv = parser.parse_args(
        ["interventions", "add", "--domain", "diet", "--title", "Cut sugar"]
    )
    assert args_iv.command == "interventions"
    assert args_iv.interventions_cmd == "add"
