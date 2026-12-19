"""Tests for Phase 2 deterministic coach analytics, readiness gating, and interventions."""

from __future__ import annotations

import datetime as dt

from sqlalchemy import create_engine
from sqlalchemy.orm import Session

from core.analytics.coach import compute_data_readiness, run_coach_analytics
from core.db.connection import ensure_schema_v2
from core.db.models import (
    DailyNote,
    Device,
    EnergyScore5m,
    HeartRate5m,
    MealEntry,
    SleepSession,
    User,
)
from core.queries.interventions import (
    create_intervention,
    delete_intervention,
    list_interventions,
    update_intervention,
)


def _setup_db() -> tuple[Session, int]:
    engine = create_engine("sqlite:///:memory:", future=True)
    ensure_schema_v2(engine, create_if_empty=True)
    now = 1_764_000_000
    sess = Session(engine)
    user = User(
        slug="default",
        display_name="Default",
        is_default=True,
        unit_system="metric",
        created_utc=now,
        updated_utc=now,
    )
    sess.add(user)
    sess.add(
        Device(
            device_mac="AA:BB:CC:DD:EE:FF",
            name="HK13_XXXX",
            first_seen_utc=now,
            last_seen_utc=now,
        )
    )
    sess.flush()
    return sess, user.user_id


def test_readiness_and_analytics_modules() -> None:
    sess, uid = _setup_db()
    try:
        base_date = dt.date(2026, 12, 1)
        for i in range(15):
            d = (base_date + dt.timedelta(days=i)).isoformat()
            ts = (
                int(dt.datetime(2026, 12, 1, 12, 0, tzinfo=dt.UTC).timestamp()) + i * 86400
            )
            sess.add(
                HeartRate5m(
                    user_id=uid,
                    source_device_mac="AA:BB:CC:DD:EE:FF",
                    local_date=d,
                    slot_index=144,
                    bucket_ts_utc=ts,
                    tz_offset_min=0,
                    bpm=68,
                )
            )
            sess.add(
                HeartRate5m(
                    user_id=uid,
                    source_device_mac="AA:BB:CC:DD:EE:FF",
                    local_date=d,
                    slot_index=154,
                    bucket_ts_utc=ts + 3000,
                    tz_offset_min=0,
                    bpm=78,
                )
            )
            sess.add(
                EnergyScore5m(
                    user_id=uid,
                    local_date=d,
                    slot_index=144,
                    score=80,
                    delta=0.0,
                    driver="test",
                    computed_utc=ts,
                )
            )
            sess.add(
                SleepSession(
                    user_id=uid,
                    source_device_mac="AA:BB:CC:DD:EE:FF",
                    local_date=d,
                    is_nap=0,
                    start_ts_utc=ts - 36000,
                    end_ts_utc=ts - 10800,
                    tz_offset_min=0,
                    total_min=420,
                    deep_min=100,
                    light_min=240,
                    rem_min=70,
                    awake_min=10,
                    protocol_version="v2",
                    segments_sha256=f"hash-{i}",
                )
            )
            sess.add(
                MealEntry(
                    user_id=uid,
                    local_date=d,
                    logged_ts_utc=ts + 600,
                    meal_type="lunch",
                    name="Chicken Bowl",
                    kcal=600.0,
                    created_utc=ts,
                    updated_utc=ts,
                )
            )
            sess.add(
                DailyNote(
                    user_id=uid,
                    local_date=d,
                    actual_sleep_start="23:30",
                    actual_sleep_end="07:00",
                    notes="",
                    created_utc=ts,
                    updated_utc=ts,
                )
            )
        sess.commit()

        readiness = compute_data_readiness(sess, uid, anchor_date="2026-12-15")
        assert readiness["modules"]["biweekly_review"]["status"] == "ready"
        assert readiness["modules"]["late_meal_sleep_impact"]["status"] == "calibrating"

        report = run_coach_analytics(sess, uid, modules=["all"], days=30, anchor_date="2026-12-15")
        assert "late_meal" in report["modules"]
        assert "post_meal" in report["modules"]
        assert report["modules"]["post_meal"]["meals_analyzed"] == 15
        assert report["modules"]["sleep_calibration"]["paired_nights"] == 15
    finally:
        sess.close()


def test_coach_interventions_crud() -> None:
    sess, uid = _setup_db()
    try:
        created = create_intervention(
            sess,
            uid,
            domain="diet",
            title="Shift dinner earlier",
            change_summary="Move dinner before 20:00",
            hypothesis="Improves overnight HRV by +5ms",
            target_metric="overnight_hrv",
            baseline_value=45.0,
            evaluation_days=14,
            created_date="2026-12-01",
        )
        assert created["status"] == "active"
        assert created["evaluate_after_date"] == "2026-12-15"

        items = list_interventions(sess, uid, status="active")
        assert len(items) == 1

        updated = update_intervention(
            sess,
            uid,
            created["intervention_id"],
            status="evaluated_worked",
            outcome_value=52.0,
            outcome_notes="HRV improved",
        )
        assert updated is not None
        assert updated["status"] == "evaluated_worked"
        assert updated["evaluated_utc"] is not None

        assert delete_intervention(sess, uid, created["intervention_id"]) is True
        assert list_interventions(sess, uid) == []
    finally:
        sess.close()
