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


def test_epic15_weekly_series_today_overlay_health_report_and_skill_cli(
    year_client: TestClient,
    monkeypatch: object,
    tmp_path: object,
) -> None:
    import importlib.util
    import json
    from pathlib import Path

    today_iso = dt.date.today().isoformat()
    now_ts = int(dt.datetime.now(dt.UTC).timestamp())

    ex = year_client.post(
        "/api/v1/workouts/exercises",
        json={
            "name": "Chest Press Machine",
            "muscle_group": "chest",
            "target_muscle": "mid_chest",
            "equipment_type": "machine",
            "weight_basis": "total",
            "demo_video_url": "https://youtube.com/watch?v=chest1",
        },
    ).json()
    ex_id = ex["exercise_id"]

    plan = year_client.post(
        "/api/v1/workouts/plans",
        json={
            "name": "Upper A",
            "workout_type": "strength",
            "goal": "hypertrophy",
            "goal_description": "Balanced upper body hypertrophy.",
            "source": "ai_generated",
            "items": [
                {
                    "exercise_id": ex_id,
                    "exercise_order": 0,
                    "purpose": "Primary chest press",
                    "target_sets": 3,
                    "target_reps_min": 8,
                    "target_reps_max": 12,
                }
            ],
        },
    ).json()

    dow = dt.date.today().weekday()
    year_client.put(
        "/api/v1/workouts/schedule",
        json=[{"schedule_type": "weekly", "day_of_week": dow, "plan_id": plan["plan_id"]}],
    )

    year_client.post(
        "/api/v1/workouts/sessions",
        json={
            "plan_id": plan["plan_id"],
            "local_date": today_iso,
            "workout_type": "mixed",
            "workout_subtype": "gym",
            "title": "Upper A",
            "start_ts_utc": now_ts - 1800,
            "end_ts_utc": now_ts,
            "active_duration_sec": 1800,
            "calories_burned": 240.0,
            "calories_source": "watch",
            "avg_hr_bpm": 132,
            "max_hr_bpm": 156,
            "items": [
                {
                    "exercise_id": ex_id,
                    "item_type": "strength",
                    "status": "completed",
                    "sets": [
                        {"set_number": 1, "set_type": "working", "weight_kg": 60.0, "reps": 10},
                    ],
                }
            ],
            "hr_samples": [
                {"measured_ts_utc": now_ts - 60, "bpm": 138, "hr_zone": 3},
                {"measured_ts_utc": now_ts - 55, "bpm": 144, "hr_zone": 3},
            ],
        },
    )

    # 1. Multi-week volume breakdown + session checklist counts
    vol_8w = year_client.get("/api/v1/workouts/volume/weekly", params={"weeks": 8})
    assert vol_8w.status_code == 200
    assert len(vol_8w.json()["weeks_breakdown"]) == 8
    assert vol_8w.json()["total_working_sets"] >= 1

    sessions_res = year_client.get("/api/v1/workouts/sessions")
    assert sessions_res.status_code == 200
    assert sessions_res.json()[0]["item_count"] == 1
    assert sessions_res.json()[0]["completed_item_count"] == 1

    # 2. Today dashboard 24h timeline workout overlay
    today_res = year_client.get("/api/v1/dashboard/today", params={"date": today_iso})
    assert today_res.status_code == 200
    workouts_overlay = today_res.json()["workouts"]
    upper_a = next((w for w in workouts_overlay if w["title"] == "Upper A"), None)
    assert upper_a is not None
    assert len(upper_a["hr_samples"]) == 2

    # 3. Health report workouts section
    report_res = year_client.get("/api/v1/health-report", params={"range": "7d", "date": today_iso})
    assert report_res.status_code == 200
    wo_report = report_res.json()["workouts"]
    assert wo_report is not None
    assert len(wo_report["recent_sessions"]) >= 1
    assert wo_report["weekly_adherence"]["adherence_pct"] == 100.0
    assert any(p["name"] == "Chest Press Machine" for p in wo_report["exercise_prs"])

    # 4. watch_api.py workouts save-plan & schedule via TestClient bridge
    skill_path = Path(__file__).resolve().parents[3] / "skills/watch-health/scripts/watch_api.py"
    spec = importlib.util.spec_from_file_location("watch_api", skill_path)
    assert spec is not None and spec.loader is not None
    watch_api = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(watch_api)

    def _fake_api_request(
        base_url: str,
        path: str,
        *,
        method: str = "GET",
        token: str | None = None,
        params: dict[str, object] | None = None,
        body: object = None,
        timeout: float = 30.0,
    ) -> object:
        res = year_client.request(method, path, params=params, json=body)
        assert res.status_code < 400, res.text
        parsed = res.json()
        return parsed if isinstance(parsed, dict) else {"data": parsed}

    monkeypatch.setattr(watch_api, "api_request", _fake_api_request)  # type: ignore[attr-defined]
    monkeypatch.setattr(  # type: ignore[attr-defined]
        watch_api, "_require_url", lambda _args: ("http://testserver", None, None)
    )

    plan_file = Path(str(tmp_path)) / "ai_plan.json"
    plan_file.write_text(
        json.dumps(
            {
                "exercises": [
                    {
                        "name": "Lat Pulldown",
                        "muscle_group": "back",
                        "target_muscle": "lats",
                        "equipment_type": "cable",
                        "weight_basis": "total",
                        "form_cues": "Pull elbows to hips",
                        "demo_video_url": "https://youtube.com/watch?v=lat1",
                    }
                ],
                "plan": {
                    "name": "Pull Day AI",
                    "workout_type": "strength",
                    "goal": "hypertrophy",
                    "goal_description": "AI-generated back & biceps split",
                    "items": [
                        {
                            "exercise_name": "Lat Pulldown",
                            "purpose": "Vertical pull width",
                            "target_sets": 3,
                            "target_reps_min": 10,
                            "target_reps_max": 12,
                        }
                    ],
                },
                "schedule": [
                    {
                        "schedule_type": "weekly",
                        "day_of_week": 1,
                        "use_saved_plan": True,
                    }
                ],
            }
        ),
        encoding="utf-8",
    )

    rc = watch_api.main(["workouts", "save-plan", "--json", str(plan_file)])
    assert rc == 0
    plans_after = year_client.get("/api/v1/workouts/plans").json()
    assert any(p["name"] == "Pull Day AI" and p["source"] == "ai_generated" for p in plans_after)
    assert watch_api.main(["workouts", "summary"]) == 0
    assert watch_api.main(["workouts", "volume", "--weeks", "8"]) == 0
    assert watch_api.main(["workouts", "plans"]) == 0
    assert watch_api.main(["workouts", "schedule"]) == 0

    # 5. Regression: workouts schedule --date / --day and PUT preserving client_uuid
    assert watch_api.main(["workouts", "schedule", "--date", "2026-12-07", "--notes", "Rest"]) == 0
    assert (
        watch_api.main(
            ["workouts", "schedule", "--date", "2026-12-07", "--notes", "Active Recovery"]
        )
        == 0
    )
    assert watch_api.main(["workouts", "schedule", "--day", "2", "--notes", "Rest"]) == 0

    sched_after = year_client.get("/api/v1/workouts/schedule").json()
    assert any(
        s["schedule_type"] == "date_override"
        and s["local_date"] == "2026-12-07"
        and s["plan_id"] is None
        and s["notes"] == "Active Recovery"
        for s in sched_after
    )
    assert any(
        s["schedule_type"] == "weekly" and s["day_of_week"] == 2 and s["notes"] == "Rest"
        for s in sched_after
    )
