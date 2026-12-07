"""Integration tests for Story 12.3: /api/v1/workouts/* REST API & mobile bidirectional sync."""

from __future__ import annotations

import datetime as dt

from fastapi.testclient import TestClient


def test_workouts_rest_api_crud_validation_and_analytics(year_client: TestClient) -> None:
    # 1. Seed beginner catalog (idempotent)
    s1 = year_client.post("/api/v1/workouts/exercises/seed-starter")
    assert s1.status_code == 200
    assert len(s1.json()) >= 25
    s2 = year_client.post("/api/v1/workouts/exercises/seed-starter")
    assert s2.status_code == 200
    assert s2.json() == []

    # 2. Custom exercise + https:// validation
    bad_ex = year_client.post(
        "/api/v1/workouts/exercises",
        json={
            "name": "Bad URL Lift",
            "muscle_group": "chest",
            "demo_video_url": "http://youtube.com/watch?v=123",
        },
    )
    assert bad_ex.status_code == 422

    good_ex = year_client.post(
        "/api/v1/workouts/exercises",
        json={
            "name": "Cable Fly",
            "muscle_group": "chest",
            "target_muscle": "inner_chest",
            "equipment_type": "cable",
            "weight_basis": "total",
            "demo_video_url": "https://youtube.com/watch?v=123",
        },
    )
    assert good_ex.status_code == 200
    ex_id = good_ex.json()["exercise_id"]

    # 3. Plan + Schedule
    plan_res = year_client.post(
        "/api/v1/workouts/plans",
        json={
            "name": "Push Day",
            "workout_type": "strength",
            "goal": "hypertrophy",
            "items": [
                {
                    "exercise_id": ex_id,
                    "exercise_order": 0,
                    "target_sets": 3,
                    "target_reps_min": 10,
                    "target_reps_max": 12,
                    "target_weight_kg": 25.0,
                    "rest_sec": 90,
                }
            ],
        },
    )
    assert plan_res.status_code == 200
    plan_id = plan_res.json()["plan_id"]
    plan_item_id = plan_res.json()["items"][0]["plan_item_id"]

    sched_res = year_client.put(
        "/api/v1/workouts/schedule",
        json=[{"schedule_type": "weekly", "day_of_week": 0, "plan_id": plan_id}],
    )
    assert sched_res.status_code == 200
    assert sched_res.json()[0]["plan_id"] == plan_id

    # 4. Log session with sets & HR samples
    today_iso = dt.date.today().isoformat()
    now_ts = int(dt.datetime.now(dt.UTC).timestamp())
    sess_res = year_client.post(
        "/api/v1/workouts/sessions",
        json={
            "plan_id": plan_id,
            "local_date": today_iso,
            "workout_type": "strength",
            "workout_subtype": "gym",
            "title": "Push Day",
            "start_ts_utc": now_ts - 1800,
            "end_ts_utc": now_ts,
            "active_duration_sec": 1800,
            "calories_burned": 210.0,
            "items": [
                {
                    "exercise_id": ex_id,
                    "plan_item_id": plan_item_id,
                    "item_type": "strength",
                    "status": "completed",
                    "sets": [
                        {"set_number": 1, "set_type": "working", "weight_kg": 25.0, "reps": 12},
                        {"set_number": 2, "set_type": "working", "weight_kg": 25.0, "reps": 12},
                    ],
                }
            ],
            "hr_samples": [
                {"measured_ts_utc": now_ts - 10, "bpm": 135, "hr_zone": 3},
                {"measured_ts_utc": now_ts - 5, "bpm": 140, "hr_zone": 3},
            ],
        },
    )
    assert sess_res.status_code == 200
    session_id = sess_res.json()["session_id"]

    detail = year_client.get(f"/api/v1/workouts/sessions/{session_id}")
    assert detail.status_code == 200
    assert len(detail.json()["items"][0]["sets"]) == 2
    assert len(detail.json()["hr_samples"]) == 2

    hist = year_client.get(f"/api/v1/workouts/exercises/{ex_id}/history")
    assert hist.status_code == 200
    assert hist.json()["prs"]["max_weight_kg"] == 25.0
    assert hist.json()["ready_to_progress"] is True

    vol = year_client.get(
        "/api/v1/workouts/volume/weekly",
        params={"start": today_iso, "end": today_iso},
    )
    assert vol.status_code == 200
    assert vol.json()["total_working_sets"] == 2

    # 5. Delete plan -> historical session stays intact
    del_p = year_client.delete(f"/api/v1/workouts/plans/{plan_id}")
    assert del_p.status_code == 200
    assert year_client.get(f"/api/v1/workouts/sessions/{session_id}").status_code == 200


def test_workout_mobile_sync_push_pull_roundtrip(year_client: TestClient) -> None:
    today_iso = dt.date.today().isoformat()
    now_ts = int(dt.datetime.now(dt.UTC).timestamp())

    push_payload = {
        "client_id": "android-test-workout-1",
        "workout_exercises": [
            {
                "client_uuid": "w-ex-11111111",
                "name": "Incline Dumbbell Press",
                "muscle_group": "chest",
                "target_muscle": "upper_chest",
                "equipment_type": "dumbbell",
                "weight_basis": "per_hand",
                "created_utc": now_ts,
                "updated_utc": now_ts,
            }
        ],
        "workout_plans": [
            {
                "client_uuid": "w-plan-11111111",
                "name": "Upper Hypertrophy",
                "workout_type": "strength",
                "goal": "hypertrophy",
                "created_utc": now_ts,
                "updated_utc": now_ts,
            }
        ],
        "workout_plan_items": [
            {
                "client_uuid": "w-pi-11111111",
                "plan_client_uuid": "w-plan-11111111",
                "exercise_client_uuid": "w-ex-11111111",
                "exercise_order": 0,
                "target_sets": 3,
                "target_reps_min": 8,
                "target_reps_max": 12,
                "created_utc": now_ts,
                "updated_utc": now_ts,
            }
        ],
        "workout_schedule": [
            {
                "client_uuid": "w-sched-11111111",
                "schedule_type": "weekly",
                "day_of_week": 1,
                "plan_client_uuid": "w-plan-11111111",
                "created_utc": now_ts,
                "updated_utc": now_ts,
            }
        ],
        "workout_sessions": [
            {
                "client_uuid": "w-sess-11111111",
                "plan_client_uuid": "w-plan-11111111",
                "local_date": today_iso,
                "tz_offset_min": 0,
                "workout_type": "strength",
                "workout_subtype": "gym",
                "title": "Upper Hypertrophy",
                "start_ts_utc": now_ts - 1200,
                "end_ts_utc": now_ts,
                "active_duration_sec": 1200,
                "calories_burned": 195.0,
                "created_utc": now_ts,
                "updated_utc": now_ts,
            }
        ],
        "workout_session_items": [
            {
                "client_uuid": "w-si-11111111",
                "session_client_uuid": "w-sess-11111111",
                "exercise_client_uuid": "w-ex-11111111",
                "plan_item_client_uuid": "w-pi-11111111",
                "item_type": "strength",
                "status": "completed",
                "planned_order": 0,
                "execution_order": 0,
                "created_utc": now_ts,
                "updated_utc": now_ts,
            }
        ],
        "workout_sets": [
            {
                "client_uuid": "w-set-11111111",
                "session_client_uuid": "w-sess-11111111",
                "session_item_client_uuid": "w-si-11111111",
                "exercise_client_uuid": "w-ex-11111111",
                "set_number": 1,
                "set_type": "working",
                "weight_kg": 20.0,
                "reps": 10,
                "created_utc": now_ts,
                "updated_utc": now_ts,
            }
        ],
        "workout_hr_samples": [
            {
                "session_client_uuid": "w-sess-11111111",
                "measured_ts_utc": now_ts - 10,
                "bpm": 128,
                "hr_zone": 2,
            },
            {
                "session_client_uuid": "w-sess-11111111",
                "measured_ts_utc": now_ts - 5,
                "bpm": 134,
                "hr_zone": 3,
            },
            # Duplicate timestamp in same batch should be ignored idempotently
            {
                "session_client_uuid": "w-sess-11111111",
                "measured_ts_utc": now_ts - 5,
                "bpm": 134,
                "hr_zone": 3,
            },
        ],
    }

    push_res = year_client.post("/api/v1/sync/mobile/push", json=push_payload)
    assert push_res.status_code == 200
    counts = push_res.json()["accepted_counts"]
    assert counts["workout_exercises"] == 1
    assert counts["workout_plans"] == 1
    assert counts["workout_plan_items"] == 1
    assert counts["workout_schedule"] == 1
    assert counts["workout_sessions"] == 1
    assert counts["workout_session_items"] == 1
    assert counts["workout_sets"] == 1
    assert counts["workout_hr_samples"] == 2

    pull_res = year_client.get(
        "/api/v1/sync/mobile/pull",
        params={"since_utc": 0, "retention_days": 30},
    )
    assert pull_res.status_code == 200
    body = pull_res.json()
    assert any(e["client_uuid"] == "w-ex-11111111" for e in body["workout_exercises"])
    assert any(p["client_uuid"] == "w-plan-11111111" for p in body["workout_plans"])
    pi = next(x for x in body["workout_plan_items"] if x["client_uuid"] == "w-pi-11111111")
    assert pi["plan_client_uuid"] == "w-plan-11111111"
    assert any(s["client_uuid"] == "w-sched-11111111" for s in body["workout_schedule"])
    assert any(s["client_uuid"] == "w-sess-11111111" for s in body["workout_sessions"])
    assert any(si["client_uuid"] == "w-si-11111111" for si in body["workout_session_items"])
    assert any(st["client_uuid"] == "w-set-11111111" for st in body["workout_sets"])
    hr_for_sess = [
        h for h in body["workout_hr_samples"] if h["session_client_uuid"] == "w-sess-11111111"
    ]
    assert len(hr_for_sess) == 2
