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
