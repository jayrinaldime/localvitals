"""Integration tests for Story 8.2: /api/v1/diet/* REST API, alcohol tagging & mobile sync."""

from __future__ import annotations

from pathlib import Path

from fastapi.testclient import TestClient

from web_dashboard.config import VizSettings
from web_dashboard.main import create_app


def test_diet_crud_copy_yesterday_and_alcohol_tagging(year_client: TestClient) -> None:
    # 1. Goals GET (default Mifflin-St Jeor) & PUT
    g_res = year_client.get("/api/v1/diet/goals")
    assert g_res.status_code == 200
    assert g_res.json()["is_default_estimate"] is True

    put_g = year_client.put(
        "/api/v1/diet/goals",
        json={
            "goal_type": "fat_loss",
            "target_rate_kg_per_week": -0.5,
            "target_kcal": 1900.0,
            "target_protein_g": 150.0,
            "workout_eatback_pct": 50,
            "water_goal_ml": 2500,
        },
    )
    assert put_g.status_code == 200
    assert put_g.json()["goal_type"] == "fat_loss"
    assert put_g.json()["target_kcal"] == 1900.0

    # 2. Foods CRUD
    f1 = year_client.post(
        "/api/v1/diet/foods",
        json={
            "name": "Chicken Breast",
            "brand": "Farm",
            "barcode": "4901234567890",
            "serving_size_label": "150g",
            "kcal": 240.0,
            "protein_g": 45.0,
            "is_favorite": True,
        },
    )
    assert f1.status_code == 201
    food_id = f1.json()["food_id"]

    foods_list = year_client.get("/api/v1/diet/foods?favorites_only=true")
    assert foods_list.status_code == 200
    assert len(foods_list.json()) == 1

    # 3. Combos CRUD
    c1 = year_client.post(
        "/api/v1/diet/combos",
        json={
            "name": "Post-Workout Meal",
            "default_meal_type": "post_workout",
            "items": [{"food_item_id": food_id, "quantity_mult": 1.5}],
        },
    )
    assert c1.status_code == 201
    assert c1.json()["total_kcal"] == 360.0
    combo_id = c1.json()["combo_id"]

    # 4. Meal Entry with alcohol_kcal > 0 -> idempotent #alcohol tag in daily_notes
    e1 = year_client.post(
        "/api/v1/diet/entries",
        json={
            "local_date": "2026-12-05",
            "meal_type": "dinner",
            "food_item_id": food_id,
            "name": "Chicken & Beer",
            "quantity_mult": 1.0,
            "serving_label": "1 meal",
            "kcal": 390.0,
            "protein_g": 45.0,
            "alcohol_kcal": 150.0,
        },
    )
    assert e1.status_code == 201
    entry_id = e1.json()["entry_id"]

    note_res = year_client.get("/api/v1/notes?from=2026-12-05&to=2026-12-05")
    assert note_res.status_code == 200
    items = note_res.json()["items"]
    assert len(items) == 1
    assert "alcohol" in items[0]["tags"]

    # 5. Copy yesterday
    copy_res = year_client.post(
        "/api/v1/diet/entries/copy-yesterday",
        json={"target_date": "2026-12-06"},
    )
    assert copy_res.status_code == 201
    assert len(copy_res.json()) == 1
    assert copy_res.json()[0]["local_date"] == "2026-12-06"

    # 6. Water log + Day + Range
    w_res = year_client.post(
        "/api/v1/diet/water",
        json={"local_date": "2026-12-05", "amount_ml": 500},
    )
    assert w_res.status_code == 201
    water_id = w_res.json()["water_id"]

    day_res = year_client.get("/api/v1/diet/day?date=2026-12-05")
    assert day_res.status_code == 200
    assert day_res.json()["totals"]["kcal"] == 390.0
    assert day_res.json()["totals"]["water_ml"] == 500

    range_res = year_client.get("/api/v1/diet/range?from=2026-12-05&to=2026-12-06")
    assert range_res.status_code == 200
    assert range_res.json()["logged_days"] == 2

    # 7. Cleanup deletes
    assert year_client.delete(f"/api/v1/diet/entries/{entry_id}").status_code == 200
    assert year_client.delete(f"/api/v1/diet/water/{water_id}").status_code == 200
    assert year_client.delete(f"/api/v1/diet/combos/{combo_id}").status_code == 200
    assert year_client.delete(f"/api/v1/diet/foods/{food_id}").status_code == 200


def test_barcode_and_ai_proxy_behavior(year_client: TestClient, monkeypatch) -> None:
    # Seed local barcode item
    year_client.post(
        "/api/v1/diet/foods",
        json={"name": "Local Match", "barcode": "111222333", "kcal": 100.0},
    )
    hit = year_client.get("/api/v1/diet/barcode/111222333")
    assert hit.status_code == 200
    assert hit.json()["name"] == "Local Match"

    # Unconfigured external OFF / VLM cleanly return 503
    monkeypatch.delenv("WATCH_OFF_API_URL", raising=False)
    monkeypatch.delenv("WATCH_VLM_API_URL", raising=False)
    assert year_client.get("/api/v1/diet/barcode/999999999").status_code == 503
    assert (
        year_client.post("/api/v1/diet/estimate-text", json={"text": "salmon rice"}).status_code
        == 503
    )


def test_mobile_sync_diet_roundtrip(year_client: TestClient) -> None:
    now = 1_765_000_100
    push_payload = {
        "client_id": "pixel-test-1",
        "food_items": [
            {
                "client_uuid": "food-uuid-0001",
                "name": "Whey Isolate",
                "kcal": 120.0,
                "protein_g": 27.0,
                "is_favorite": True,
                "source": "manual",
                "created_utc": now,
                "updated_utc": now,
            }
        ],
        "meal_combos": [
            {
                "client_uuid": "combo-uuid-0001",
                "name": "Shake",
                "default_meal_type": "post_workout",
                "created_utc": now,
                "updated_utc": now,
            }
        ],
        "meal_combo_items": [
            {
                "client_uuid": "ci-uuid-0001",
                "combo_client_uuid": "combo-uuid-0001",
                "food_client_uuid": "food-uuid-0001",
                "quantity_mult": 1.0,
                "sort_order": 0,
                "created_utc": now,
                "updated_utc": now,
            }
        ],
        "nutrition_goals": [
            {
                "client_uuid": "goal-uuid-0001",
                "goal_type": "lean_bulk",
                "target_rate_kg_per_week": 0.25,
                "target_kcal": 2900.0,
                "target_protein_g": 160.0,
                "workout_eatback_pct": 0,
                "water_goal_ml": 3000,
                "is_active": True,
                "created_utc": now,
                "updated_utc": now,
            }
        ],
        "meal_entries": [
            {
                "client_uuid": "meal-uuid-0001",
                "local_date": "2026-12-06",
                "logged_ts_utc": now,
                "meal_type": "post_workout",
                "food_client_uuid": "food-uuid-0001",
                "name": "Whey Isolate",
                "quantity_mult": 1.0,
                "serving_label": "1 scoop",
                "kcal": 120.0,
                "protein_g": 27.0,
                "alcohol_kcal": 80.0,
                "source": "manual",
                "created_utc": now,
                "updated_utc": now,
            }
        ],
        "water_logs": [
            {
                "client_uuid": "water-uuid-0001",
                "local_date": "2026-12-06",
                "logged_ts_utc": now,
                "amount_ml": 600,
                "created_utc": now,
                "updated_utc": now,
            }
        ],
    }

    push_res = year_client.post("/api/v1/sync/mobile/push", json=push_payload)
    assert push_res.status_code == 200
    counts = push_res.json()["accepted_counts"]
    assert counts["food_items"] == 1
    assert counts["meal_combos"] == 1
    assert counts["meal_combo_items"] == 1
    assert counts["nutrition_goals"] == 1
    assert counts["meal_entries"] == 1
    assert counts["water_logs"] == 1

    pull_res = year_client.get(
        "/api/v1/sync/mobile/pull",
        params={"since_utc": 0, "retention_days": 90, "include_intraday": False},
    )
    assert pull_res.status_code == 200
    pulled = pull_res.json()
    assert len(pulled["food_items"]) >= 1
    assert any(f["client_uuid"] == "food-uuid-0001" for f in pulled["food_items"])
    assert any(c["client_uuid"] == "combo-uuid-0001" for c in pulled["meal_combos"])
    assert any(ci["combo_client_uuid"] == "combo-uuid-0001" for ci in pulled["meal_combo_items"])
    assert any(g["client_uuid"] == "goal-uuid-0001" for g in pulled["nutrition_goals"])
    assert any(m["client_uuid"] == "meal-uuid-0001" for m in pulled["meal_entries"])
    assert any(w["client_uuid"] == "water-uuid-0001" for w in pulled["water_logs"])
    # Verify alcohol auto-tag was created for 2026-12-06
    assert any(
        n["local_date"] == "2026-12-06" and "alcohol" in (n["tags_json"] or "")
        for n in pulled["daily_notes"]
    )


def test_diet_routes_require_bearer_token(tmp_path: Path) -> None:
    db_path = tmp_path / "auth_diet.db"
    settings = VizSettings(
        db_url=f"sqlite:///{db_path}",
        api_token="secret-diet-token",  # noqa: S106
    )
    app = create_app(settings=settings, db_path=db_path, ensure_schema=True)
    with TestClient(app) as client:
        unauth = client.get("/api/v1/diet/goals")
        assert unauth.status_code == 401
        auth = client.get(
            "/api/v1/diet/goals",
            headers={"Authorization": "Bearer secret-diet-token"},
        )
        # 404 (no profile yet) proves auth middleware passed!
        assert auth.status_code == 404


def test_pending_meal_photos_sync_upload_multi_angle_resolve_and_delete(
    year_client: TestClient,
) -> None:
    import uuid as _uuid

    now_utc = 1_765_000_000
    group_uuid = str(_uuid.uuid4())
    p1_uuid = str(_uuid.uuid4())
    p2_uuid = str(_uuid.uuid4())
    p3_uuid = str(_uuid.uuid4())

    push_payload = {
        "client_id": "android-photo-test",
        "pending_meal_photos": [
            {
                "client_uuid": p1_uuid,
                "meal_group_uuid": group_uuid,
                "local_date": "2026-12-08",
                "captured_ts_utc": now_utc,
                "meal_type": "lunch",
                "notes": "Angle 1",
                "location_label": "Tokyo Cafe",
                "latitude": 35.6812,
                "longitude": 139.7671,
                "status": "pending",
                "has_image": False,
                "created_utc": now_utc,
                "updated_utc": now_utc,
            },
            {
                "client_uuid": p2_uuid,
                "meal_group_uuid": group_uuid,
                "local_date": "2026-12-08",
                "captured_ts_utc": now_utc + 5,
                "meal_type": "lunch",
                "notes": "Angle 2",
                "status": "pending",
                "has_image": False,
                "created_utc": now_utc + 5,
                "updated_utc": now_utc + 5,
            },
            {
                "client_uuid": p3_uuid,
                "meal_group_uuid": str(_uuid.uuid4()),
                "local_date": "2026-12-08",
                "captured_ts_utc": now_utc + 100,
                "meal_type": "snack",
                "status": "pending",
                "has_image": False,
                "created_utc": now_utc + 100,
                "updated_utc": now_utc + 100,
            },
        ],
    }
    push_res = year_client.post("/api/v1/sync/mobile/push", json=push_payload)
    assert push_res.status_code == 200
    assert push_res.json()["accepted_counts"]["pending_meal_photos"] == 3

    # Reject non-JPEG payload
    bad_img = year_client.post(
        f"/api/v1/diet/pending-photos/{p1_uuid}/image",
        content=b"not-a-jpeg",
        headers={"Content-Type": "image/jpeg"},
    )
    assert bad_img.status_code == 400

    # Upload valid JPEGs for p1 and p2
    jpeg_bytes = b"\xff\xd8\xff\xe0\x00\x10JFIF\x00\x01\x01\x00\x00\x01\x00\x01\x00\x00\xff\xd9"
    for puuid in (p1_uuid, p2_uuid):
        up_res = year_client.post(
            f"/api/v1/diet/pending-photos/{puuid}/image",
            content=jpeg_bytes,
            headers={"Content-Type": "image/jpeg"},
        )
        assert up_res.status_code == 200
        assert up_res.json()["has_image"] is True

    # Serve JPEG
    img_res = year_client.get(f"/api/v1/diet/pending-photos/{p1_uuid}/image")
    assert img_res.status_code == 200
    assert img_res.headers["content-type"] == "image/jpeg"
    assert img_res.content == jpeg_bytes

    # List pending photos
    list_res = year_client.get("/api/v1/diet/pending-photos", params={"status": "pending"})
    assert list_res.status_code == 200
    listed = list_res.json()
    assert len(listed) == 3
    assert listed[0]["maps_url"] == "https://maps.google.com/?q=35.6812,139.7671"

    # Resolve p1 with resolve_group=True -> resolves p1 + p2 into 1 MealEntry
    resolve_res = year_client.post(
        f"/api/v1/diet/pending-photos/{p1_uuid}/resolve",
        json={
            "name": "Salmon Bento",
            "kcal": 680.0,
            "protein_g": 42.0,
            "carbs_g": 70.0,
            "fat_g": 22.0,
            "alcohol_kcal": 70.0,
            "resolve_group": True,
        },
    )
    assert resolve_res.status_code == 200
    entry = resolve_res.json()
    assert entry["name"] == "Salmon Bento"
    assert entry["meal_type"] == "lunch"
    assert entry["logged_ts_utc"] == now_utc
    assert entry["photo_uuids"] == [p1_uuid, p2_uuid]
    assert entry["latitude"] == 35.6812
    assert entry["longitude"] == 139.7671

    # Verify query_diet_day exposes photo_uuids & GPS
    day_res = year_client.get("/api/v1/diet/day", params={"date": "2026-12-08"})
    assert day_res.status_code == 200
    day_entries = day_res.json()["entries"]
    assert len(day_entries) == 1
    assert day_entries[0]["photo_uuids"] == [p1_uuid, p2_uuid]
    assert day_entries[0]["latitude"] == 35.6812

    # Dismiss p3
    dismiss_res = year_client.post(f"/api/v1/diet/pending-photos/{p3_uuid}/dismiss")
    assert dismiss_res.status_code == 200
    assert dismiss_res.json()["status"] == "dismissed"

    # Delete p2 (soft-delete + unlink file)
    del_res = year_client.delete(f"/api/v1/diet/pending-photos/{p2_uuid}")
    assert del_res.status_code == 200
    assert del_res.json()["deleted"] is True

    # Image for deleted p2 is gone
    missing_img = year_client.get(f"/api/v1/diet/pending-photos/{p2_uuid}/image")
    assert missing_img.status_code == 404

    # Pull sync reflects p1 (logged), p2 (deleted tombstone), and p3 (dismissed)
    pull_res = year_client.get(
        "/api/v1/sync/mobile/pull",
        params={"since_utc": 0, "retention_days": 90, "include_intraday": False},
    )
    assert pull_res.status_code == 200
    pulled_photos = {p["client_uuid"]: p for p in pull_res.json()["pending_meal_photos"]}
    assert pulled_photos[p1_uuid]["status"] == "logged"
    assert pulled_photos[p1_uuid]["meal_entry_client_uuid"] == entry["client_uuid"]
    assert pulled_photos[p2_uuid]["deleted_utc"] is not None
    assert pulled_photos[p2_uuid]["has_image"] is False
    assert pulled_photos[p3_uuid]["status"] == "dismissed"
