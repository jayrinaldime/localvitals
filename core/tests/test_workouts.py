"""Unit tests for the 8-table workout ORM, PR/volume analytics, calorie reconciliation & seed."""

from __future__ import annotations

from pathlib import Path

import pytest
from sqlalchemy.exc import IntegrityError

from core.db.connection import (
    build_app_write_engine,
    build_session_factory,
    get_sync_version_token,
)
from core.db.models import (
    Activity15m,
    Device,
    User,
    WorkoutExercise,
    WorkoutHrSample,
    WorkoutPlan,
    WorkoutPlanItem,
    WorkoutSchedule,
    WorkoutSession,
    WorkoutSessionItem,
    WorkoutSet,
)
from core.queries.workouts import (
    BEGINNER_EXERCISE_CATALOG,
    compute_epley_1rm,
    compute_hr_zone,
    compute_tanaka_max_hr,
    effective_set_volume_kg,
    query_exercise_history_and_prs,
    query_weekly_volume,
    reconcile_daily_workout_calories,
    seed_beginner_exercises,
)


def _setup_user(sess) -> User:
    now = 1_765_000_000
    user = User(
        slug="test-athlete",
        display_name="Test Athlete",
        timezone="UTC",
        unit_system="metric",
        merge_strategy="max",
        birth_year=1996,
        is_default=1,
        created_utc=now,
        updated_utc=now,
    )
    sess.add(user)
    sess.flush()
    return user


def test_workout_schema_plan_deletion_and_timed_sets(tmp_path: Path) -> None:
    engine = build_app_write_engine(f"sqlite:///{tmp_path / 'w1.db'}")
    factory = build_session_factory(engine)
    now = 1_765_000_000

    with factory() as sess, sess.begin():
        user = _setup_user(sess)
        tok_before = get_sync_version_token(sess, user.user_id)

        ex_press = WorkoutExercise(
            user_id=user.user_id,
            client_uuid="ex-1",
            name="Chest Press Machine",
            muscle_group="chest",
            target_muscle="mid_chest",
            equipment_type="machine",
            weight_basis="total",
            created_utc=now,
            updated_utc=now,
        )
        ex_plank = WorkoutExercise(
            user_id=user.user_id,
            client_uuid="ex-2",
            name="Plank",
            muscle_group="core",
            target_muscle="transverse_abdominis",
            equipment_type="bodyweight",
            weight_basis="bodyweight",
            created_utc=now,
            updated_utc=now,
        )
        sess.add_all([ex_press, ex_plank])
        sess.flush()

        plan = WorkoutPlan(
            user_id=user.user_id,
            client_uuid="plan-1",
            name="Upper A",
            workout_type="strength",
            goal="hypertrophy",
            created_utc=now,
            updated_utc=now,
        )
        sess.add(plan)
        sess.flush()

        plan_item = WorkoutPlanItem(
            user_id=user.user_id,
            client_uuid="pi-1",
            plan_id=plan.plan_id,
            exercise_id=ex_press.exercise_id,
            exercise_order=0,
            target_sets=3,
            target_reps_min=8,
            target_reps_max=12,
            created_utc=now,
            updated_utc=now,
        )
        sched = WorkoutSchedule(
            user_id=user.user_id,
            client_uuid="sched-1",
            schedule_type="weekly",
            day_of_week=0,
            plan_id=plan.plan_id,
            created_utc=now,
            updated_utc=now,
        )
        sess.add_all([plan_item, sched])
        sess.flush()

        session_row = WorkoutSession(
            user_id=user.user_id,
            client_uuid="sess-1",
            plan_id=plan.plan_id,
            local_date="2026-12-07",
            tz_offset_min=0,
            workout_type="strength",
            workout_subtype="gym",
            title="Upper A",
            start_ts_utc=now,
            end_ts_utc=now + 2400,
            active_duration_sec=2400,
            calories_burned=220.0,
            calories_source="estimated",
            created_utc=now,
            updated_utc=now,
        )
        sess.add(session_row)
        sess.flush()

        item_press = WorkoutSessionItem(
            user_id=user.user_id,
            client_uuid="si-1",
            session_id=session_row.session_id,
            exercise_id=ex_press.exercise_id,
            plan_item_id=plan_item.plan_item_id,
            item_type="strength",
            status="completed",
            planned_order=0,
            execution_order=0,
            created_utc=now,
            updated_utc=now,
        )
        item_plank = WorkoutSessionItem(
            user_id=user.user_id,
            client_uuid="si-2",
            session_id=session_row.session_id,
            exercise_id=ex_plank.exercise_id,
            item_type="timed",
            status="completed",
            planned_order=1,
            execution_order=1,
            created_utc=now,
            updated_utc=now,
        )
        sess.add_all([item_press, item_plank])
        sess.flush()

        # Timed set (reps=None, duration_sec=60)
        timed_set = WorkoutSet(
            user_id=user.user_id,
            client_uuid="set-plank-1",
            session_id=session_row.session_id,
            session_item_id=item_plank.session_item_id,
            exercise_id=ex_plank.exercise_id,
            set_number=1,
            set_type="working",
            weight_kg=0.0,
            reps=None,
            duration_sec=60,
            created_utc=now,
            updated_utc=now,
        )
        hr_sample = WorkoutHrSample(
            session_id=session_row.session_id,
            measured_ts_utc=now + 5,
            bpm=132,
            hr_zone=3,
        )
        sess.add_all([timed_set, hr_sample])
        sess.flush()

        tok_after = get_sync_version_token(sess, user.user_id)
        assert tok_after != tok_before

        # Delete plan -> ON DELETE SET NULL preserves session, session_item, and schedule
        sess.delete(plan)
        sess.flush()
        sess.expire_all()

        reloaded_sess = sess.get(WorkoutSession, session_row.session_id)
        assert reloaded_sess is not None and reloaded_sess.plan_id is None
        reloaded_si = sess.get(WorkoutSessionItem, item_press.session_item_id)
        assert reloaded_si is not None and reloaded_si.plan_item_id is None
        reloaded_sched = sess.get(WorkoutSchedule, sched.schedule_id)
        assert reloaded_sched is not None and reloaded_sched.plan_id is None

    # Invalid set (both reps and duration_sec NULL) violates CHECK constraint
    with factory() as sess, pytest.raises(IntegrityError):
        bad_set = WorkoutSet(
            user_id=1,
            client_uuid="set-bad",
            session_id=1,
            session_item_id=1,
            exercise_id=1,
            set_number=2,
            set_type="working",
            weight_kg=20.0,
            reps=None,
            duration_sec=None,
            created_utc=now,
            updated_utc=now,
        )
        sess.add(bad_set)
        sess.commit()


def test_pr_volume_tanaka_and_seed_idempotency(tmp_path: Path) -> None:
    engine = build_app_write_engine(f"sqlite:///{tmp_path / 'w2.db'}")
    factory = build_session_factory(engine)
    now = 1_765_000_000

    assert compute_tanaka_max_hr(1996, reference_year=2026) == 187
    assert compute_tanaka_max_hr(None) == 190
    assert compute_hr_zone(100, 190) == 1
    assert compute_hr_zone(140, 190) == 3
    assert compute_hr_zone(175, 190) == 5
    assert compute_epley_1rm(100.0, 1) == 100.0
    assert compute_epley_1rm(60.0, 10) == 80.0
    assert effective_set_volume_kg(15.0, 10, "per_hand") == 300.0
    assert effective_set_volume_kg(0.0, 10, "bodyweight") == 0.0

    with factory() as sess, sess.begin():
        user = _setup_user(sess)
        first_seed = seed_beginner_exercises(sess, user.user_id, now_utc=now)
        assert len(first_seed) == len(BEGINNER_EXERCISE_CATALOG)
        second_seed = seed_beginner_exercises(sess, user.user_id, now_utc=now + 10)
        assert second_seed == []

        curl = next(e for e in first_seed if e.name == "Dumbbell Bicep Curl")
        assert curl.weight_basis == "per_hand"

        plan = WorkoutPlan(
            user_id=user.user_id,
            client_uuid="p-1",
            name="Arms",
            workout_type="strength",
            goal="hypertrophy",
            created_utc=now,
            updated_utc=now,
        )
        sess.add(plan)
        sess.flush()
        sess.add(
            WorkoutPlanItem(
                user_id=user.user_id,
                client_uuid="pi-curl",
                plan_id=plan.plan_id,
                exercise_id=curl.exercise_id,
                target_sets=2,
                target_reps_min=8,
                target_reps_max=12,
                created_utc=now,
                updated_utc=now,
            )
        )

        ws_row = WorkoutSession(
            user_id=user.user_id,
            client_uuid="s-curl",
            local_date="2026-12-07",
            tz_offset_min=0,
            workout_type="strength",
            workout_subtype="gym",
            title="Arms",
            start_ts_utc=now,
            end_ts_utc=now + 1800,
            active_duration_sec=1800,
            calories_burned=180.0,
            created_utc=now,
            updated_utc=now,
        )
        sess.add(ws_row)
        sess.flush()
        si_row = WorkoutSessionItem(
            user_id=user.user_id,
            client_uuid="si-curl",
            session_id=ws_row.session_id,
            exercise_id=curl.exercise_id,
            status="completed",
            created_utc=now,
            updated_utc=now,
        )
        sess.add(si_row)
        sess.flush()

        # 1 warmup (excluded from working volume/PRs) + 2 working sets hitting target_reps_max=12
        sess.add_all(
            [
                WorkoutSet(
                    user_id=user.user_id,
                    client_uuid="w1",
                    session_id=ws_row.session_id,
                    session_item_id=si_row.session_item_id,
                    exercise_id=curl.exercise_id,
                    set_number=1,
                    set_type="warmup",
                    weight_kg=7.5,
                    reps=12,
                    created_utc=now,
                    updated_utc=now,
                ),
                WorkoutSet(
                    user_id=user.user_id,
                    client_uuid="w2",
                    session_id=ws_row.session_id,
                    session_item_id=si_row.session_item_id,
                    exercise_id=curl.exercise_id,
                    set_number=2,
                    set_type="working",
                    weight_kg=12.5,
                    reps=12,
                    created_utc=now,
                    updated_utc=now,
                ),
                WorkoutSet(
                    user_id=user.user_id,
                    client_uuid="w3",
                    session_id=ws_row.session_id,
                    session_item_id=si_row.session_item_id,
                    exercise_id=curl.exercise_id,
                    set_number=3,
                    set_type="working",
                    weight_kg=12.5,
                    reps=13,
                    created_utc=now,
                    updated_utc=now,
                ),
            ]
        )
        sess.flush()

        hist = query_exercise_history_and_prs(sess, user.user_id, curl.exercise_id)
        assert hist.prs.max_weight_kg == 12.5
        assert hist.prs.max_reps_at_max_weight == 13
        assert hist.prs.total_working_sets == 2
        # per_hand: 12.5 * 2 * (12 + 13) = 625.0 kg
        assert hist.prs.total_volume_kg == 625.0
        assert hist.ready_to_progress is True

        weekly = query_weekly_volume(sess, user.user_id, "2026-12-01", "2026-12-07")
        assert weekly.total_working_sets == 2
        assert weekly.total_volume_kg == 625.0
        assert weekly.by_muscle_group[0].muscle_group == "biceps"
        assert weekly.by_target_muscle[0].target_muscle == "biceps_brachii"


def test_daily_calorie_reconciliation(tmp_path: Path) -> None:
    engine = build_app_write_engine(f"sqlite:///{tmp_path / 'w3.db'}")
    factory = build_session_factory(engine)
    base_ts = 1_765_065_600  # 2025-12-07 00:00:00 UTC

    with factory() as sess, sess.begin():
        user = _setup_user(sess)
        dev = Device(
            device_mac="AA:BB:CC:DD:EE:FF",
            name="HK13_XXXX",
            first_seen_utc=base_ts,
            last_seen_utc=base_ts,
        )
        sess.add(dev)
        sess.flush()

        # Workout from +3600 to +5400 (30 min), 250 kcal reported by treadmill
        sess.add(
            WorkoutSession(
                user_id=user.user_id,
                client_uuid="sess-cardio",
                source_device_mac=dev.device_mac,
                local_date="2026-12-07",
                tz_offset_min=0,
                workout_type="cardio",
                workout_subtype="treadmill",
                title="Treadmill",
                start_ts_utc=base_ts + 3600,
                end_ts_utc=base_ts + 5400,
                active_duration_sec=1800,
                calories_burned=250.0,
                calories_source="machine",
                created_utc=base_ts,
                updated_utc=base_ts,
            )
        )
        # Overlapping watch buckets: 120 + 110 = 230 kcal (< 250)
        # Non-overlapping watch bucket: 90 kcal
        sess.add_all(
            [
                Activity15m(
                    user_id=user.user_id,
                    source_device_mac=dev.device_mac,
                    local_date="2026-12-07",
                    slot_index=4,
                    bucket_ts_utc=base_ts + 3600,
                    tz_offset_min=0,
                    steps=1200,
                    calories=120,
                    distance_m=900,
                ),
                Activity15m(
                    user_id=user.user_id,
                    source_device_mac=dev.device_mac,
                    local_date="2026-12-07",
                    slot_index=5,
                    bucket_ts_utc=base_ts + 4500,
                    tz_offset_min=0,
                    steps=1100,
                    calories=110,
                    distance_m=850,
                ),
                Activity15m(
                    user_id=user.user_id,
                    source_device_mac=dev.device_mac,
                    local_date="2026-12-07",
                    slot_index=20,
                    bucket_ts_utc=base_ts + 18000,
                    tz_offset_min=0,
                    steps=900,
                    calories=90,
                    distance_m=700,
                ),
            ]
        )
        sess.flush()

        rec = reconcile_daily_workout_calories(sess, user.user_id, "2026-12-07")
        assert rec.workout_kcal == 250.0
        assert rec.watch_overlap_kcal == 230.0
        assert rec.reconciled_workout_kcal == 250.0
        assert rec.non_workout_watch_kcal == 90.0
        assert rec.total_active_kcal == 340.0
