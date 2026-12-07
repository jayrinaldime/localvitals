"""Unit tests for Story 8.1: Core Diet ORM, Goal Budgets, Adaptive TDEE & Smart Ranking."""

from __future__ import annotations

import datetime as dt

import pytest
from sqlalchemy import create_engine, event
from sqlalchemy.orm import Session

from core.db.connection import get_sync_version_token
from core.db.migrations import ensure_schema_v2
from core.db.models import (
    EXPORTABLE_TABLES,
    Base,
    BodyWeightLog,
    DailyActivitySummary,
    Device,
    FoodItem,
    MealCombo,
    MealComboItem,
    MealEntry,
    NutritionGoal,
    SchemaMigration,
    User,
    WaterLog,
)
from core.queries.diet import (
    compute_adaptive_tdee,
    compute_default_nutrition_goal,
    compute_effective_target_kcal,
    evaluate_goal_alert,
    query_diet_day,
    query_diet_range,
    query_meal_combos,
    query_smart_food_items,
)


@pytest.fixture
def db_session() -> Session:
    engine = create_engine("sqlite:///:memory:", future=True)

    @event.listens_for(engine, "connect")
    def _fk_on(dbapi_conn, _rec) -> None:
        cur = dbapi_conn.cursor()
        cur.execute("PRAGMA foreign_keys = ON;")
        cur.close()

    Base.metadata.create_all(engine)
    with Session(engine) as sess:
        now = 1_765_000_000
        sess.add(SchemaMigration(version=2, name="multi_user_profiles", applied_utc=now))
        sess.add(
            User(
                user_id=1,
                slug="alice",
                display_name="Alice",
                timezone="UTC",
                unit_system="metric",
                merge_strategy="max",
                birth_year=1995,
                sex="female",
                height_cm=165.0,
                is_default=1,
                created_utc=now,
                updated_utc=now,
            )
        )
        sess.commit()
        yield sess


def test_diet_tables_registered_and_upgrade_v2(tmp_path) -> None:
    db_path = tmp_path / "v2.db"
    engine = create_engine(f"sqlite:///{db_path}", future=True)
    ensure_schema_v2(engine, create_if_empty=True)
    for table in (
        "food_items",
        "meal_combos",
        "meal_combo_items",
        "nutrition_goals",
        "meal_entries",
        "water_logs",
    ):
        assert table in EXPORTABLE_TABLES


def test_diet_cascade_delete_on_user(db_session: Session) -> None:
    now = 1_765_000_000
    food = FoodItem(
        user_id=1,
        client_uuid="f-1",
        name="Greek Yogurt",
        kcal=130.0,
        protein_g=15.0,
        created_utc=now,
        updated_utc=now,
    )
    db_session.add(food)
    db_session.flush()

    combo = MealCombo(
        user_id=1, client_uuid="c-1", name="Breakfast", created_utc=now, updated_utc=now
    )
    db_session.add(combo)
    db_session.flush()

    db_session.add(
        MealComboItem(
            user_id=1,
            client_uuid="ci-1",
            combo_id=combo.combo_id,
            food_item_id=food.food_id,
            quantity_mult=1.5,
            created_utc=now,
            updated_utc=now,
        )
    )
    db_session.add(
        NutritionGoal(
            user_id=1,
            client_uuid="g-1",
            goal_type="fat_loss",
            target_rate_kg_per_week=-0.5,
            target_kcal=1800.0,
            target_protein_g=130.0,
            created_utc=now,
            updated_utc=now,
        )
    )
    db_session.add(
        MealEntry(
            user_id=1,
            client_uuid="m-1",
            local_date="2026-12-01",
            logged_ts_utc=now,
            meal_type="breakfast",
            food_item_id=food.food_id,
            name="Greek Yogurt",
            quantity_mult=1.0,
            serving_label="1 cup",
            kcal=130.0,
            protein_g=15.0,
            created_utc=now,
            updated_utc=now,
        )
    )
    db_session.add(
        WaterLog(
            user_id=1,
            client_uuid="w-1",
            local_date="2026-12-01",
            logged_ts_utc=now,
            amount_ml=500,
            created_utc=now,
            updated_utc=now,
        )
    )
    db_session.commit()

    tok_before = get_sync_version_token(db_session, user_id=1)
    user = db_session.get(User, 1)
    assert user is not None
    db_session.delete(user)
    db_session.commit()

    assert db_session.query(FoodItem).count() == 0
    assert db_session.query(MealCombo).count() == 0
    assert db_session.query(MealComboItem).count() == 0
    assert db_session.query(NutritionGoal).count() == 0
    assert db_session.query(MealEntry).count() == 0
    assert db_session.query(WaterLog).count() == 0
    assert get_sync_version_token(db_session, user_id=1) != tok_before


def test_mifflin_st_jeor_and_all_five_goal_polarities() -> None:
    cut_goal = compute_default_nutrition_goal(
        user_id=1, weight_kg=80.0, height_cm=180.0, age_years=30, sex="male", goal_type="fat_loss"
    )
    bulk_goal = compute_default_nutrition_goal(
        user_id=1, weight_kg=80.0, height_cm=180.0, age_years=30, sex="male", goal_type="lean_bulk"
    )
    assert cut_goal.target_kcal < bulk_goal.target_kcal
    assert cut_goal.target_protein_g == 160.0  # 2.0 * 80
    assert bulk_goal.target_protein_g == 144.0  # 1.8 * 80

    # Workout eatback toggle (0% vs 50%)
    assert compute_effective_target_kcal(2000.0, 400.0, 0) == 2000.0
    assert compute_effective_target_kcal(2000.0, 400.0, 50) == 2200.0

    # 1. fat_loss polarity
    assert (
        evaluate_goal_alert(
            goal_type="fat_loss", consumed_kcal=2000.0, effective_target_kcal=2000.0
        )
        == "on_track"
    )
    assert (
        evaluate_goal_alert(
            goal_type="fat_loss", consumed_kcal=2300.0, effective_target_kcal=2000.0
        )
        == "over_cut"
    )
    assert (
        evaluate_goal_alert(
            goal_type="fat_loss", consumed_kcal=1200.0, effective_target_kcal=2000.0
        )
        == "under_cut"
    )

    # 2. lean_bulk polarity
    assert (
        evaluate_goal_alert(
            goal_type="lean_bulk", consumed_kcal=2800.0, effective_target_kcal=2800.0
        )
        == "on_track"
    )
    assert (
        evaluate_goal_alert(
            goal_type="lean_bulk", consumed_kcal=2300.0, effective_target_kcal=2800.0
        )
        == "under_bulk"
    )
    assert (
        evaluate_goal_alert(
            goal_type="lean_bulk", consumed_kcal=3600.0, effective_target_kcal=2800.0
        )
        == "over_bulk"
    )

    # 3-5. recomp, maintenance, performance band polarity
    for mode in ("recomp", "maintenance", "performance"):
        assert (
            evaluate_goal_alert(goal_type=mode, consumed_kcal=2200.0, effective_target_kcal=2200.0)
            == "on_track"
        )
        assert (
            evaluate_goal_alert(goal_type=mode, consumed_kcal=2500.0, effective_target_kcal=2200.0)
            == "above_band"
        )
        assert (
            evaluate_goal_alert(goal_type=mode, consumed_kcal=1800.0, effective_target_kcal=2200.0)
            == "below_band"
        )


def test_adaptive_tdee_insufficient_and_valid(db_session: Session) -> None:
    res_empty = compute_adaptive_tdee(db_session, user_id=1, end_date="2026-12-28")
    assert res_empty.status == "insufficient_data"
    assert res_empty.adaptive_tdee_kcal is None

    # Populate 21 days of ~2000 kcal intake; weight drops 70.0 -> 69.0 kg (-1 kg in 20 days)
    # Daily deficit = 7700 / 20 = 385 kcal -> TDEE ~ 2385 kcal
    base_d = dt.date(2026, 12, 1)
    for i in range(21):
        d = base_d + dt.timedelta(days=i)
        ts = int(dt.datetime(d.year, d.month, d.day, 12, 0, tzinfo=dt.UTC).timestamp())
        db_session.add(
            MealEntry(
                user_id=1,
                client_uuid=f"m-{i}",
                local_date=d.isoformat(),
                logged_ts_utc=ts,
                meal_type="lunch",
                name="Lunch",
                quantity_mult=1.0,
                serving_label="1 meal",
                kcal=2000.0,
                created_utc=ts,
                updated_utc=ts,
            )
        )
    # Weigh-ins at start and end
    for idx, (day_off, weight) in enumerate([(0, 70.0), (1, 70.0), (19, 69.0), (20, 69.0)]):
        d = base_d + dt.timedelta(days=day_off)
        ts = int(dt.datetime(d.year, d.month, d.day, 7, 0, tzinfo=dt.UTC).timestamp())
        db_session.add(
            BodyWeightLog(
                user_id=1,
                client_uuid=f"bw-{idx}",
                local_date=d.isoformat(),
                measured_ts_utc=ts,
                weight_kg=weight,
                created_utc=ts,
                updated_utc=ts,
            )
        )
    db_session.commit()

    res = compute_adaptive_tdee(db_session, user_id=1, end_date="2026-12-21", window_days=28)
    assert res.status == "ok"
    assert res.logged_days == 21
    assert res.avg_daily_kcal == 2000.0
    assert res.weight_change_kg == -1.0
    assert res.adaptive_tdee_kcal is not None
    assert 2350.0 <= res.adaptive_tdee_kcal <= 2450.0


def test_smart_ranking_and_day_summary(db_session: Session) -> None:
    now = 1_765_000_000
    f_fav = FoodItem(
        user_id=1,
        client_uuid="f1",
        name="Oats",
        kcal=300.0,
        protein_g=10.0,
        is_favorite=1,
        created_utc=now,
        updated_utc=now,
    )
    f_weekly = FoodItem(
        user_id=1,
        client_uuid="f2",
        name="Salmon Bowl",
        kcal=600.0,
        protein_g=40.0,
        is_favorite=0,
        created_utc=now,
        updated_utc=now,
    )
    f_old = FoodItem(
        user_id=1,
        client_uuid="f3",
        name="Rare Cookie",
        kcal=200.0,
        is_favorite=0,
        created_utc=now,
        updated_utc=now,
    )
    db_session.add_all([f_fav, f_weekly, f_old])
    db_session.flush()

    # Log weekly item 7 days ago at lunch
    ts_7d = now - 7 * 86400
    for idx in range(3):
        db_session.add(
            MealEntry(
                user_id=1,
                client_uuid=f"mw-{idx}",
                local_date="2026-11-29",
                logged_ts_utc=ts_7d,
                meal_type="lunch",
                food_item_id=f_weekly.food_id,
                name="Salmon Bowl",
                quantity_mult=1.0,
                serving_label="1 bowl",
                kcal=600.0,
                protein_g=40.0,
                created_utc=ts_7d,
                updated_utc=ts_7d,
            )
        )
    db_session.commit()

    ranked = query_smart_food_items(db_session, user_id=1, meal_type="lunch", now_utc=now)
    names = [r.name for r in ranked]
    assert names.index("Rare Cookie") > names.index("Salmon Bowl")
    assert names[0] in {"Oats", "Salmon Bowl"}

    # Check combo + day + range
    combo = MealCombo(
        user_id=1,
        client_uuid="cb-1",
        name="Power Lunch",
        default_meal_type="lunch",
        created_utc=now,
        updated_utc=now,
    )
    db_session.add(combo)
    db_session.flush()
    db_session.add(
        MealComboItem(
            user_id=1,
            client_uuid="cbi-1",
            combo_id=combo.combo_id,
            food_item_id=f_weekly.food_id,
            quantity_mult=1.0,
            created_utc=now,
            updated_utc=now,
        )
    )
    db_session.add(
        Device(
            device_mac="AA:BB:CC:DD:EE:FF", name="HK13_XXXX", first_seen_utc=now, last_seen_utc=now
        )
    )
    db_session.flush()
    db_session.add(
        DailyActivitySummary(
            user_id=1,
            source_device_mac="AA:BB:CC:DD:EE:FF",
            local_date="2026-11-29",
            total_steps=8500,
            running_steps=0,
            calories=320,
            distance_m=6000,
            active_seconds=1800,
            updated_utc=now,
        )
    )
    db_session.add(
        WaterLog(
            user_id=1,
            client_uuid="wl-1",
            local_date="2026-11-29",
            logged_ts_utc=ts_7d,
            amount_ml=750,
            created_utc=ts_7d,
            updated_utc=ts_7d,
        )
    )
    db_session.commit()

    combos = query_meal_combos(db_session, user_id=1)
    assert len(combos) == 1
    assert combos[0].total_kcal == 600.0

    day = query_diet_day(db_session, user_id=1, local_date="2026-11-29")
    assert day.totals.kcal == 1800.0
    assert day.totals.water_ml == 750
    assert day.goal_summary.steps == 8500
    assert len(day.meal_markers) == 3

    rng = query_diet_range(db_session, user_id=1, from_date="2026-11-28", to_date="2026-11-30")
    assert rng.logged_days == 1
    assert rng.avg_kcal == 1800.0

    from core.queries.report import build_health_report

    report = build_health_report(db_session, target_date="2026-11-29", user_ref=1)
    assert report["diet_summary"] is not None
    ds = report["diet_summary"]
    assert ds["today"]["local_date"] == "2026-11-29"
    assert ds["today"]["kcal"] == 1800.0
    assert ds["today"]["water_ml"] == 750
    assert ds["avg_7d"]["logged_days"] == 1
    assert ds["avg_7d"]["avg_kcal"] == 1800.0
    assert ds["goal"]["goal_type"] in {
        "maintenance",
        "fat_loss",
        "lean_bulk",
        "recomp",
        "performance",
    }
