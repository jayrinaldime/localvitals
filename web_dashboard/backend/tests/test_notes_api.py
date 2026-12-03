"""Tests for /api/v1/notes CRUD, sleep duration math, validation, and search."""

from __future__ import annotations

from fastapi.testclient import TestClient


def test_get_missing_note_returns_default_with_watch_sleep(year_client: TestClient) -> None:
    res = year_client.get("/api/v1/notes/2026-11-29")
    assert res.status_code == 200
    body = res.json()
    assert body["local_date"] == "2026-11-29"
    assert body["exists"] is False
    assert body["actual_sleep_start"] is None
    assert body["actual_sleep_end"] is None
    assert body["actual_sleep_duration_min"] is None
    assert body["notes"] == ""
    assert body["tags"] == []
    assert body["nap_windows"] == []
    # Watch sleep is populated from synthetic_year_db
    assert body["watch_sleep_total_min"] == 480
    assert body["watch_sleep_start"] is not None
    assert body["watch_sleep_end"] is not None


def test_upsert_update_list_and_delete_note(year_client: TestClient) -> None:
    # Create overnight sleep clarification (23:30 -> 07:15 = 7h 45m = 465 min)
    put_res = year_client.put(
        "/api/v1/notes/2026-11-28",
        json={
            "actual_sleep_start": "23:30",
            "actual_sleep_end": "07:15",
            "actual_sleep_quality": 4,
            "nap_windows": [{"start": "14:00", "end": "14:35", "note": "post-lunch nap"}],
            "tags": ["Workout", " late_caffeine ", "workout"],
            "notes": "Went for a 5k run. Watch missed first hour of sleep.",
        },
    )
    assert put_res.status_code == 200
    created = put_res.json()
    assert created["exists"] is True
    assert created["actual_sleep_duration_min"] == 465
    assert created["actual_sleep_quality"] == 4
    assert created["tags"] == ["workout", "late_caffeine"]
    assert len(created["nap_windows"]) == 1
    assert created["nap_windows"][0]["start"] == "14:00"
    assert created["created_utc"] is not None
    assert created["updated_utc"] is not None

    # Update same day note
    upd_res = year_client.put(
        "/api/v1/notes/2026-11-28",
        json={
            "actual_sleep_start": "00:15",
            "actual_sleep_end": "07:30",
            "actual_sleep_quality": 5,
            "nap_windows": [],
            "tags": ["workout"],
            "notes": "Updated wake time after checking alarm log.",
        },
    )
    assert upd_res.status_code == 200
    updated = upd_res.json()
    assert updated["actual_sleep_duration_min"] == 435
    assert updated["actual_sleep_quality"] == 5
    assert updated["created_utc"] == created["created_utc"]
    assert updated["updated_utc"] >= created["updated_utc"]

    # List & search notes
    list_res = year_client.get("/api/v1/notes?q=alarm")
    assert list_res.status_code == 200
    listed = list_res.json()
    assert listed["total"] == 1
    assert listed["items"][0]["local_date"] == "2026-11-28"

    # Non-matching search
    empty_search = year_client.get("/api/v1/notes?q=nonexistent_token_xyz")
    assert empty_search.status_code == 200
    assert empty_search.json()["total"] == 0

    # Delete note
    del_res = year_client.delete("/api/v1/notes/2026-11-28")
    assert del_res.status_code == 200
    assert del_res.json() == {"local_date": "2026-11-28", "deleted": True}

    # Idempotent delete
    del_again = year_client.delete("/api/v1/notes/2026-11-28")
    assert del_again.status_code == 200
    assert del_again.json() == {"local_date": "2026-11-28", "deleted": False}

    # Verify GET returns exists=False again
    after_del = year_client.get("/api/v1/notes/2026-11-28")
    assert after_del.status_code == 200
    assert after_del.json()["exists"] is False


def test_all_note_fields_are_optional(empty_client: TestClient) -> None:
    # Create a user profile first (empty DB has 0 users until onboarding)
    assert empty_client.post("/api/v1/users", json={"display_name": "Alex"}).status_code == 201
    # Notes-only payload (no sleep times, quality, naps, or tags)
    res1 = empty_client.put(
        "/api/v1/notes/2026-11-27",
        json={"notes": "Just a quick note without sleep times."},
    )
    assert res1.status_code == 200
    body1 = res1.json()
    assert body1["exists"] is True
    assert body1["notes"] == "Just a quick note without sleep times."
    assert body1["actual_sleep_start"] is None
    assert body1["actual_sleep_end"] is None

    # Empty strings for times & null notes should also succeed cleanly
    res2 = empty_client.put(
        "/api/v1/notes/2026-11-26",
        json={
            "actual_sleep_start": "",
            "actual_sleep_end": "",
            "notes": None,
            "tags": ["rest_day"],
        },
    )
    assert res2.status_code == 200
    body2 = res2.json()
    assert body2["actual_sleep_start"] is None
    assert body2["actual_sleep_end"] is None
    assert body2["notes"] == ""
    assert body2["tags"] == ["rest_day"]


def test_notes_validation_errors(empty_client: TestClient) -> None:
    assert empty_client.get("/api/v1/notes/not-a-date").status_code == 422
    assert (
        empty_client.put(
            "/api/v1/notes/2026-11-29",
            json={"actual_sleep_start": "25:99", "notes": "bad time"},
        ).status_code
        == 422
    )
    assert (
        empty_client.put(
            "/api/v1/notes/2026-11-29",
            json={"actual_sleep_quality": 9, "notes": "bad quality"},
        ).status_code
        == 422
    )


def test_logged_sleep_overrides_today_and_range_dashboards(year_client: TestClient) -> None:
    target_date = "2026-11-29"

    # 1. Before adding a note, Today & 7D Range use watch-measured sleep (480 min = 8h 00m)
    today_before = year_client.get(f"/api/v1/dashboard/today?date={target_date}")
    assert today_before.status_code == 200
    sleep_kpi_before = next(k for k in today_before.json()["kpis"] if k["key"] == "sleep")
    assert sleep_kpi_before["value"] == 480.0
    assert sleep_kpi_before["formatted_value"] == "8h 00m"
    assert sleep_kpi_before["status_badge"] is None

    range_before = year_client.get(f"/api/v1/dashboard/range?range=7d&anchor={target_date}")
    assert range_before.status_code == 200
    day_before = next(d for d in range_before.json()["daily"] if d["date"] == target_date)
    assert day_before["sleep_total_min"] == 480
    assert day_before["sleep_source"] == "watch"

    # 2. Save a Daily Note specifying actual sleep 22:30 -> 07:30 (540 min = 9h 00m)
    put_res = year_client.put(
        f"/api/v1/notes/{target_date}",
        json={
            "actual_sleep_start": "22:30",
            "actual_sleep_end": "07:30",
            "notes": "Watch missed the first hour of sleep.",
        },
    )
    assert put_res.status_code == 200
    assert put_res.json()["actual_sleep_duration_min"] == 540

    # 3. Today dashboard immediately reflects logged sleep (cache invalidated via sync token)
    today_after = year_client.get(f"/api/v1/dashboard/today?date={target_date}")
    assert today_after.status_code == 200
    sleep_kpi_after = next(k for k in today_after.json()["kpis"] if k["key"] == "sleep")
    assert sleep_kpi_after["value"] == 540.0
    assert sleep_kpi_after["formatted_value"] == "9h 00m"
    assert sleep_kpi_after["status_badge"] == "Logged"
    assert "22:30→07:30" in sleep_kpi_after["subtitle"]
    assert "Watch 8h 00m" in sleep_kpi_after["subtitle"]

    # 4. 7D Range dashboard reflects logged sleep duration, bedtime/wake hours, and KPI badge
    range_after = year_client.get(f"/api/v1/dashboard/range?range=7d&anchor={target_date}")
    assert range_after.status_code == 200
    range_body = range_after.json()
    day_after = next(d for d in range_body["daily"] if d["date"] == target_date)
    assert day_after["sleep_total_min"] == 540
    assert day_after["sleep_source"] == "note"
    assert day_after["watch_sleep_total_min"] == 480
    assert day_after["bedtime_hour"] == 22.5
    assert day_after["waketime_hour"] == 7.5
    range_sleep_kpi = next(k for k in range_body["kpis"] if k["key"] == "sleep")
    assert range_sleep_kpi["status_badge"] == "Logged"
    assert "1d logged" in range_sleep_kpi["subtitle"]

    # 5. Deleting the note reverts Today & Range back to watch-measured sleep immediately
    del_res = year_client.delete(f"/api/v1/notes/{target_date}")
    assert del_res.status_code == 200
    assert del_res.json()["deleted"] is True

    today_reverted = year_client.get(f"/api/v1/dashboard/today?date={target_date}")
    assert today_reverted.status_code == 200
    sleep_kpi_reverted = next(k for k in today_reverted.json()["kpis"] if k["key"] == "sleep")
    assert sleep_kpi_reverted["value"] == 480.0
    assert sleep_kpi_reverted["status_badge"] is None

    range_reverted = year_client.get(f"/api/v1/dashboard/range?range=7d&anchor={target_date}")
    assert range_reverted.status_code == 200
    day_reverted = next(d for d in range_reverted.json()["daily"] if d["date"] == target_date)
    assert day_reverted["sleep_total_min"] == 480
    assert day_reverted["sleep_source"] == "watch"


def test_partial_logged_sleep_falls_back_to_watch_boundary(year_client: TestClient) -> None:
    target_date = "2026-11-29"
    # Watch recorded 480m on this day; fetch watch_sleep_end to compute expected duration
    note_before = year_client.get(f"/api/v1/notes/{target_date}").json()
    watch_end = note_before["watch_sleep_end"]
    assert watch_end is not None

    # User only overrides actual_sleep_start (leaves actual_sleep_end blank)
    put_res = year_client.put(
        f"/api/v1/notes/{target_date}",
        json={"actual_sleep_start": "01:50", "notes": "Fell asleep later than watch thought."},
    )
    assert put_res.status_code == 200
    saved = put_res.json()
    assert saved["actual_sleep_start"] == "01:50"
    assert saved["actual_sleep_end"] is None
    assert saved["actual_sleep_duration_min"] is not None
    expected_min = saved["actual_sleep_duration_min"]

    today = year_client.get(f"/api/v1/dashboard/today?date={target_date}").json()
    sleep_kpi = next(k for k in today["kpis"] if k["key"] == "sleep")
    assert sleep_kpi["value"] == float(expected_min)
    assert sleep_kpi["status_badge"] == "Logged"
    assert f"01:50→{watch_end}" in sleep_kpi["subtitle"]

    rng = year_client.get(f"/api/v1/dashboard/range?range=7d&anchor={target_date}").json()
    day_row = next(d for d in rng["daily"] if d["date"] == target_date)
    assert day_row["sleep_total_min"] == expected_min
    assert day_row["sleep_source"] == "note"
    assert day_row["bedtime_hour"] == round(1 + 50 / 60, 2)

    # Cleanup
    assert year_client.delete(f"/api/v1/notes/{target_date}").status_code == 200


def test_previous_day_includes_next_day_evening_sleep_spillover(year_client: TestClient) -> None:
    # In synthetic_year_db, weekday sleep starts at 23:30 on the previous evening,
    # while weekend sleep starts at 00:30 after midnight.
    # 1. 2026-11-26 (Thu) should include 2026-11-27 (Fri, started 23:30 Thu) for evening display,
    #    while keeping 2026-11-26's own Sleep KPI (430m).
    thu = year_client.get("/api/v1/dashboard/today?date=2026-11-26")
    assert thu.status_code == 200
    thu_body = thu.json()
    thu_dates = {s["local_date"] for s in thu_body["sleep_sessions"]}
    assert thu_dates == {"2026-11-26", "2026-11-27"}
    thu_kpi = next(k for k in thu_body["kpis"] if k["key"] == "sleep")
    assert thu_kpi["value"] == 430.0

    # 2. 2026-11-28 (Sat) should NOT include 2026-11-29 (Sun, started 00:30 Sun after midnight).
    sat = year_client.get("/api/v1/dashboard/today?date=2026-11-28")
    assert sat.status_code == 200
    sat_dates = {s["local_date"] for s in sat.json()["sleep_sessions"]}
    assert sat_dates == {"2026-11-28"}
