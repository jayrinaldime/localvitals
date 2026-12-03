"""Tests for /api/v1/body weight & height CRUD, BMI, deltas, profile isolation, and report."""

from __future__ import annotations

from fastapi.testclient import TestClient


def test_body_summary_empty_initial(year_client: TestClient) -> None:
    res = year_client.get("/api/v1/body/summary")
    assert res.status_code == 200
    data = res.json()
    assert data["latest_weight"] is None
    assert data["latest_height"] is None
    assert data["bmi"] is None
    assert data["bmi_category"] is None
    assert data["weight_count"] == 0
    assert data["height_count"] == 0


def test_weight_and_height_crud_bmi_and_profile_height_sync(year_client: TestClient) -> None:
    v0 = year_client.get("/api/v1/version").json()["sync_version"]

    # Add two height logs (growth over time)
    h1 = year_client.post(
        "/api/v1/body/height",
        json={"local_date": "2026-01-01", "height_cm": 173.0, "notes": "Jan checkup"},
    )
    assert h1.status_code == 201
    h1_id = h1.json()["log_id"]

    h2 = year_client.post(
        "/api/v1/body/height",
        json={"local_date": "2026-11-28", "height_cm": 175.0, "notes": "Nov checkup"},
    )
    assert h2.status_code == 201
    h2_id = h2.json()["log_id"]

    # Verify users.height_cm automatically synced to latest height log (175.0)
    users = year_client.get("/api/v1/users").json()
    default_user = next(u for u in users if u["is_default"])
    assert default_user["height_cm"] == 175.0

    # Add two weight logs (35 days apart)
    w1 = year_client.post(
        "/api/v1/body/weight",
        json={
            "local_date": "2026-10-20",
            "weight_kg": 74.0,
            "body_fat_pct": 19.5,
            "notes": "Start cut",
        },
    )
    assert w1.status_code == 201
    w1_id = w1.json()["log_id"]

    w2 = year_client.post(
        "/api/v1/body/weight",
        json={
            "local_date": "2026-11-28",
            "weight_kg": 70.0,
            "body_fat_pct": 17.2,
            "notes": "Morning fasted",
        },
    )
    assert w2.status_code == 201
    w2_id = w2.json()["log_id"]

    # Version token must advance
    v1 = year_client.get("/api/v1/version").json()["sync_version"]
    assert v1 != v0

    # Verify summary: BMI = 70 / (1.75^2) = 22.9 (normal), 30d delta = -4.0, height delta = +2.0
    summary = year_client.get("/api/v1/body/summary").json()
    assert summary["latest_weight"]["weight_kg"] == 70.0
    assert summary["latest_height"]["height_cm"] == 175.0
    assert summary["bmi"] == 22.9
    assert summary["bmi_category"] == "normal"
    assert summary["weight_delta_30d_kg"] == -4.0
    assert summary["height_delta_total_cm"] == 2.0
    assert summary["weight_count"] == 2
    assert summary["height_count"] == 2
    assert len(summary["weight_trend"]) == 2
    assert len(summary["height_trend"]) == 2

    # Update latest weight
    upd_w = year_client.put(
        f"/api/v1/body/weight/{w2_id}",
        json={"weight_kg": 71.0, "notes": "Updated note"},
    )
    assert upd_w.status_code == 200
    assert upd_w.json()["weight_kg"] == 71.0
    assert upd_w.json()["notes"] == "Updated note"

    # Update latest height and verify profile height syncs
    upd_h = year_client.put(
        f"/api/v1/body/height/{h2_id}",
        json={"height_cm": 176.0},
    )
    assert upd_h.status_code == 200
    assert upd_h.json()["height_cm"] == 176.0
    users_after_upd = year_client.get("/api/v1/users").json()
    assert next(u for u in users_after_upd if u["is_default"])["height_cm"] == 176.0

    # Set birth_year & sex on default user so health-report includes age & demographics
    default_uid = next(u for u in users_after_upd if u["is_default"])["user_id"]
    upd_u = year_client.put(
        f"/api/v1/users/{default_uid}",
        json={"birth_year": 1995, "sex": "male"},
    )
    assert upd_u.status_code == 200

    # Verify health-report includes profile demographics (age, sex, height) and body_metrics
    rep = year_client.get("/api/v1/health-report?range=30d").json()
    assert rep["profile"]["birth_year"] == 1995
    assert isinstance(rep["profile"]["age_years"], int) and rep["profile"]["age_years"] >= 20
    assert rep["profile"]["sex"] == "male"
    assert rep["profile"]["height_cm"] == 176.0
    assert rep["body_metrics"]["latest_weight_kg"] == 71.0
    assert rep["body_metrics"]["latest_height_cm"] == 176.0
    assert rep["body_metrics"]["bmi"] == 22.9
    assert len(rep["body_metrics"]["recent_weight_logs"]) == 2

    # Delete latest height -> users.height_cm falls back to remaining height log (173.0)
    del_h2 = year_client.delete(f"/api/v1/body/height/{h2_id}")
    assert del_h2.status_code == 200
    assert del_h2.json()["deleted"] is True
    users_after_del = year_client.get("/api/v1/users").json()
    assert next(u for u in users_after_del if u["is_default"])["height_cm"] == 173.0

    # Cleanup remaining logs
    assert year_client.delete(f"/api/v1/body/height/{h1_id}").status_code == 200
    assert year_client.delete(f"/api/v1/body/weight/{w1_id}").status_code == 200
    assert year_client.delete(f"/api/v1/body/weight/{w2_id}").status_code == 200


def test_body_metrics_profile_isolation(year_client: TestClient) -> None:
    # Create a second profile
    u2_res = year_client.post(
        "/api/v1/users",
        json={"display_name": "Second User", "slug": "second-user", "unit_system": "imperial"},
    )
    assert u2_res.status_code == 201
    u2_id = u2_res.json()["user_id"]

    # Log weight & height for second user
    w_res = year_client.post(
        f"/api/v1/body/weight?user_id={u2_id}",
        json={"local_date": "2026-11-28", "weight_kg": 60.0},
    )
    assert w_res.status_code == 201
    u2_w_id = w_res.json()["log_id"]

    h_res = year_client.post(
        f"/api/v1/body/height?user_id={u2_id}",
        json={"local_date": "2026-11-28", "height_cm": 165.0},
    )
    assert h_res.status_code == 201

    # Default user should not see second user's logs or be able to delete them
    default_sum = year_client.get("/api/v1/body/summary").json()
    assert default_sum["weight_count"] == 0
    assert default_sum["height_count"] == 0

    cross_del = year_client.delete(f"/api/v1/body/weight/{u2_w_id}")
    assert cross_del.status_code == 404

    # Second user sees their own logs and imperial unit_system
    u2_sum = year_client.get(f"/api/v1/body/summary?user_id={u2_id}").json()
    assert u2_sum["unit_system"] == "imperial"
    assert u2_sum["latest_weight"]["weight_kg"] == 60.0
    assert u2_sum["latest_height"]["height_cm"] == 165.0
    assert u2_sum["bmi"] == 22.0


def test_body_metrics_validation_errors(year_client: TestClient) -> None:
    assert (
        year_client.post(
            "/api/v1/body/weight",
            json={"local_date": "not-a-date", "weight_kg": 70.0},
        ).status_code
        == 422
    )
    assert (
        year_client.post(
            "/api/v1/body/weight",
            json={"local_date": "2026-11-28", "weight_kg": -5.0},
        ).status_code
        == 422
    )
    assert (
        year_client.post(
            "/api/v1/body/height",
            json={"local_date": "2026-11-28", "height_cm": 350.0},
        ).status_code
        == 422
    )
