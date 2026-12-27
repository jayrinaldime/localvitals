"""Deterministic cross-domain analytics & data-readiness gating for the Health Coach."""

from __future__ import annotations

import datetime as dt
import math
import statistics
from collections import defaultdict
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from core.analytics.skin_temp import (
    SKIN_TEMP_ELEVATED_DELTA_C,
    compute_skin_temp_baseline,
)
from core.db.models import (
    Activity15m,
    BodyWeightLog,
    DailyNote,
    EnergyScore5m,
    HeartRate5m,
    MealEntry,
    SleepSession,
    WaterLog,
    WorkoutSession,
    WorkoutSet,
)
from core.queries.rollups import query_daily_rollups
from core.queries.schemas import DailyMetricRow

CAFFEINE_KEYWORDS = (
    "coffee",
    "espresso",
    "latte",
    "americano",
    "matcha",
    "caffeine",
    "energy drink",
)


def _readiness_entry(
    module: str,
    days_available: int,
    min_days: int,
    *,
    extra_count: int | None = None,
    min_count: int | None = None,
    unit_label: str = "days",
) -> dict[str, Any]:
    if days_available >= min_days and (
        extra_count is None or min_count is None or extra_count >= min_count
    ):
        status = "ready"
    elif days_available >= max(3, min_days // 3) or (extra_count is not None and extra_count >= 3):
        status = "calibrating"
    else:
        status = "insufficient_data"

    payload: dict[str, Any] = {
        "module": module,
        "status": status,
        "days_available": int(days_available),
        "min_days": int(min_days),
        "progress": f"{min(days_available, min_days)}/{min_days} {unit_label}",
    }
    if extra_count is not None and min_count is not None:
        payload["samples_available"] = int(extra_count)
        payload["min_samples"] = int(min_count)
    return payload


def _mean(vals: list[float]) -> float | None:
    return round(statistics.fmean(vals), 2) if vals else None


def _delta(a: list[float], b: list[float]) -> float | None:
    if not a or not b:
        return None
    return round(statistics.fmean(a) - statistics.fmean(b), 2)


def _date_bounds(days: int, anchor_date: str | None = None) -> tuple[str, str]:
    end = dt.date.fromisoformat(anchor_date) if anchor_date else dt.datetime.now(dt.UTC).date()
    start = end - dt.timedelta(days=max(1, days) - 1)
    return start.isoformat(), end.isoformat()


def compute_data_readiness(
    session: Session,
    user_id: int,
    *,
    anchor_date: str | None = None,
) -> dict[str, Any]:
    """Evaluate longitudinal data readiness per coaching & cross-domain module."""
    hr_days = int(
        session.execute(
            select(func.count(func.distinct(HeartRate5m.local_date))).where(
                HeartRate5m.user_id == user_id
            )
        ).scalar()
        or 0
    )
    sleep_days = int(
        session.execute(
            select(func.count(func.distinct(SleepSession.local_date))).where(
                SleepSession.user_id == user_id, SleepSession.is_nap == 0
            )
        ).scalar()
        or 0
    )
    weight_days = int(
        session.execute(
            select(func.count(func.distinct(BodyWeightLog.local_date))).where(
                BodyWeightLog.user_id == user_id, BodyWeightLog.deleted_utc.is_(None)
            )
        ).scalar()
        or 0
    )
    meal_days = int(
        session.execute(
            select(func.count(func.distinct(MealEntry.local_date))).where(
                MealEntry.user_id == user_id, MealEntry.deleted_utc.is_(None)
            )
        ).scalar()
        or 0
    )
    meal_count = int(
        session.execute(
            select(func.count(MealEntry.entry_id)).where(
                MealEntry.user_id == user_id, MealEntry.deleted_utc.is_(None)
            )
        ).scalar()
        or 0
    )
    workout_count = int(
        session.execute(
            select(func.count(WorkoutSession.session_id)).where(
                WorkoutSession.user_id == user_id, WorkoutSession.deleted_utc.is_(None)
            )
        ).scalar()
        or 0
    )
    workout_days = int(
        session.execute(
            select(func.count(func.distinct(WorkoutSession.local_date))).where(
                WorkoutSession.user_id == user_id, WorkoutSession.deleted_utc.is_(None)
            )
        ).scalar()
        or 0
    )
    labeled_sleep_nights = int(
        session.execute(
            select(func.count(DailyNote.local_date)).where(
                DailyNote.user_id == user_id,
                DailyNote.deleted_utc.is_(None),
                DailyNote.actual_sleep_start.is_not(None),
                DailyNote.actual_sleep_end.is_not(None),
            )
        ).scalar()
        or 0
    )

    wear_days = max(hr_days, sleep_days)
    modules = {
        "biweekly_review": _readiness_entry(
            "biweekly_review",
            min(wear_days, max(meal_days, weight_days)),
            14,
        ),
        "early_illness_detection": _readiness_entry("early_illness_detection", wear_days, 21),
        "post_meal_hr_energy": _readiness_entry(
            "post_meal_hr_energy",
            min(hr_days, meal_days),
            21,
            extra_count=meal_count,
            min_count=60,
        ),
        "late_meal_sleep_impact": _readiness_entry(
            "late_meal_sleep_impact", min(sleep_days, meal_days), 28
        ),
        "caffeine_fluid_cutoff": _readiness_entry(
            "caffeine_fluid_cutoff", min(sleep_days, meal_days), 28
        ),
        "neat_compensation": _readiness_entry(
            "neat_compensation", min(wear_days, max(meal_days, workout_days)), 28
        ),
        "weekend_drift": _readiness_entry("weekend_drift", wear_days, 28),
        "gym_session_predictors": _readiness_entry(
            "gym_session_predictors",
            min(wear_days, workout_days * 3),
            42,
            extra_count=workout_count,
            min_count=18,
        ),
        "fatigue_deload_timing": _readiness_entry(
            "fatigue_deload_timing",
            min(wear_days, workout_days * 3),
            42,
            extra_count=workout_count,
            min_count=12,
        ),
        "multi_sensor_sleep_calibration": _readiness_entry(
            "multi_sensor_sleep_calibration",
            min(sleep_days, labeled_sleep_nights),
            84,
            extra_count=labeled_sleep_nights,
            min_count=90,
            unit_label="nights",
        ),
    }

    ready_count = sum(1 for m in modules.values() if m["status"] == "ready")
    return {
        "anchor_date": anchor_date or dt.datetime.now(dt.UTC).date().isoformat(),
        "counts": {
            "hr_days": hr_days,
            "sleep_days": sleep_days,
            "weight_days": weight_days,
            "meal_days": meal_days,
            "meal_count": meal_count,
            "workout_days": workout_days,
            "workout_count": workout_count,
            "labeled_sleep_nights": labeled_sleep_nights,
        },
        "ready_modules": ready_count,
        "total_modules": len(modules),
        "modules": modules,
    }


def _load_rollups_map(
    session: Session, user_id: int, start_date: str, end_date: str
) -> dict[str, DailyMetricRow]:
    rows = query_daily_rollups(
        session,
        start_date=start_date,
        end_date=end_date,
        user_id=user_id,
    )
    return {r.date: r for r in rows}


def analyze_late_meal_sleep_impact(
    session: Session, user_id: int, *, days: int = 60, anchor_date: str | None = None
) -> dict[str, Any]:
    """Compare nights following late dinners (<3h before sleep) vs earlier dinners."""
    readiness = compute_data_readiness(session, user_id, anchor_date=anchor_date)["modules"][
        "late_meal_sleep_impact"
    ]
    start_date, end_date = _date_bounds(days, anchor_date)
    rollups = _load_rollups_map(session, user_id, start_date, end_date)
    meals = (
        session.execute(
            select(MealEntry).where(
                MealEntry.user_id == user_id,
                MealEntry.deleted_utc.is_(None),
                MealEntry.local_date >= start_date,
                MealEntry.local_date <= end_date,
            )
        )
        .scalars()
        .all()
    )
    last_meal_by_day: dict[str, MealEntry] = {}
    for m in meals:
        prev = last_meal_by_day.get(m.local_date)
        if prev is None or m.logged_ts_utc > prev.logged_ts_utc:
            last_meal_by_day[m.local_date] = m

    late_hrv: list[float] = []
    early_hrv: list[float] = []
    late_rhr: list[float] = []
    early_rhr: list[float] = []
    late_eff: list[float] = []
    early_eff: list[float] = []

    for d_str, last_meal in last_meal_by_day.items():
        next_day = (dt.date.fromisoformat(d_str) + dt.timedelta(days=1)).isoformat()
        row = rollups.get(next_day) or rollups.get(d_str)
        if row is None or row.bedtime_hour is None:
            continue
        meal_dt = dt.datetime.fromtimestamp(last_meal.logged_ts_utc, tz=dt.UTC)
        meal_hour = meal_dt.hour + meal_dt.minute / 60.0
        bed_h = row.bedtime_hour
        if bed_h < meal_hour:
            bed_h += 24.0
        hours_before_bed = bed_h - meal_hour
        is_late = hours_before_bed < 3.0
        if row.overnight_hrv is not None:
            (late_hrv if is_late else early_hrv).append(row.overnight_hrv)
        if row.resting_hr is not None:
            (late_rhr if is_late else early_rhr).append(row.resting_hr)
        if row.sleep_efficiency_pct is not None:
            (late_eff if is_late else early_eff).append(row.sleep_efficiency_pct)

    return {
        "readiness": readiness,
        "window_days": days,
        "late_nights": max(len(late_hrv), len(late_rhr), len(late_eff)),
        "early_nights": max(len(early_hrv), len(early_rhr), len(early_eff)),
        "late_vs_early_delta": {
            "overnight_hrv_ms": _delta(late_hrv, early_hrv),
            "resting_hr_bpm": _delta(late_rhr, early_rhr),
            "sleep_efficiency_pct": _delta(late_eff, early_eff),
        },
    }


def analyze_caffeine_fluid_cutoff(
    session: Session, user_id: int, *, days: int = 60, anchor_date: str | None = None
) -> dict[str, Any]:
    """Evaluate late caffeine (>14:00) and late evening water (>20:00) vs sleep."""
    readiness = compute_data_readiness(session, user_id, anchor_date=anchor_date)["modules"][
        "caffeine_fluid_cutoff"
    ]
    start_date, end_date = _date_bounds(days, anchor_date)
    rollups = _load_rollups_map(session, user_id, start_date, end_date)
    notes = (
        session.execute(
            select(DailyNote).where(
                DailyNote.user_id == user_id,
                DailyNote.deleted_utc.is_(None),
                DailyNote.local_date >= start_date,
                DailyNote.local_date <= end_date,
            )
        )
        .scalars()
        .all()
    )
    late_caf_days: set[str] = set()
    for n in notes:
        if n.tags_json and "late_caffeine" in n.tags_json:
            late_caf_days.add(n.local_date)

    meals = (
        session.execute(
            select(MealEntry).where(
                MealEntry.user_id == user_id,
                MealEntry.deleted_utc.is_(None),
                MealEntry.local_date >= start_date,
                MealEntry.local_date <= end_date,
            )
        )
        .scalars()
        .all()
    )
    for m in meals:
        lname = m.name.lower()
        if any(kw in lname for kw in CAFFEINE_KEYWORDS):
            h = dt.datetime.fromtimestamp(m.logged_ts_utc, tz=dt.UTC).hour
            if h >= 14:
                late_caf_days.add(m.local_date)

    caf_sleep: list[float] = []
    clean_sleep: list[float] = []
    caf_deep: list[float] = []
    clean_deep: list[float] = []
    for d_str, row in rollups.items():
        if row.sleep_total_min is None:
            continue
        is_caf = d_str in late_caf_days
        (caf_sleep if is_caf else clean_sleep).append(float(row.sleep_total_min))
        if row.sleep_deep_min is not None:
            (caf_deep if is_caf else clean_deep).append(float(row.sleep_deep_min))

    late_water_days: set[str] = set()
    waters = (
        session.execute(
            select(WaterLog).where(
                WaterLog.user_id == user_id,
                WaterLog.deleted_utc.is_(None),
                WaterLog.local_date >= start_date,
                WaterLog.local_date <= end_date,
            )
        )
        .scalars()
        .all()
    )
    for w in waters:
        h = dt.datetime.fromtimestamp(w.logged_ts_utc, tz=dt.UTC).hour
        if h >= 20:
            late_water_days.add(w.local_date)

    late_water_eff = [
        rollups[d].sleep_efficiency_pct
        for d in late_water_days
        if d in rollups and rollups[d].sleep_efficiency_pct is not None
    ]
    normal_water_eff = [
        r.sleep_efficiency_pct
        for d, r in rollups.items()
        if d not in late_water_days and r.sleep_efficiency_pct is not None
    ]

    return {
        "readiness": readiness,
        "late_caffeine_days": len(late_caf_days),
        "late_caffeine_sleep_delta_min": _delta(caf_sleep, clean_sleep),
        "late_caffeine_deep_delta_min": _delta(caf_deep, clean_deep),
        "late_fluid_days": len(late_water_days),
        "late_fluid_efficiency_delta_pct": _delta(late_water_eff, normal_water_eff),
    }


def analyze_neat_compensation(
    session: Session, user_id: int, *, days: int = 60, anchor_date: str | None = None
) -> dict[str, Any]:
    """Compare daily step counts on workout days vs rest days."""
    readiness = compute_data_readiness(session, user_id, anchor_date=anchor_date)["modules"][
        "neat_compensation"
    ]
    start_date, end_date = _date_bounds(days, anchor_date)
    rollups = _load_rollups_map(session, user_id, start_date, end_date)
    workout_dates = set(
        session.execute(
            select(WorkoutSession.local_date).where(
                WorkoutSession.user_id == user_id,
                WorkoutSession.deleted_utc.is_(None),
                WorkoutSession.local_date >= start_date,
                WorkoutSession.local_date <= end_date,
            )
        )
        .scalars()
        .all()
    )
    train_steps = [
        float(r.steps)
        for d, r in rollups.items()
        if d in workout_dates and r.steps is not None and r.is_complete
    ]
    rest_steps = [
        float(r.steps)
        for d, r in rollups.items()
        if d not in workout_dates and r.steps is not None and r.is_complete
    ]
    return {
        "readiness": readiness,
        "training_day_avg_steps": _mean(train_steps),
        "rest_day_avg_steps": _mean(rest_steps),
        "training_minus_rest_steps": _delta(train_steps, rest_steps),
        "training_days": len(train_steps),
        "rest_days": len(rest_steps),
    }


def analyze_weekend_drift(
    session: Session, user_id: int, *, days: int = 60, anchor_date: str | None = None
) -> dict[str, Any]:
    """Compare weekday (Mon-Thu) vs weekend (Fri-Sun) sleep, steps, and recovery."""
    readiness = compute_data_readiness(session, user_id, anchor_date=anchor_date)["modules"][
        "weekend_drift"
    ]
    start_date, end_date = _date_bounds(days, anchor_date)
    rollups = _load_rollups_map(session, user_id, start_date, end_date)

    wd_sleep, we_sleep = [], []
    wd_steps, we_steps = [], []
    wd_hrv, we_hrv = [], []
    wd_bed, we_bed = [], []
    for d_str, r in rollups.items():
        dow = dt.date.fromisoformat(d_str).weekday()  # 0=Mon..6=Sun
        is_we = dow >= 4  # Fri-Sun
        if r.sleep_total_min is not None:
            (we_sleep if is_we else wd_sleep).append(float(r.sleep_total_min))
        if r.steps is not None and r.is_complete:
            (we_steps if is_we else wd_steps).append(float(r.steps))
        if r.overnight_hrv is not None:
            (we_hrv if is_we else wd_hrv).append(r.overnight_hrv)
        if r.bedtime_hour is not None:
            (we_bed if is_we else wd_bed).append(r.bedtime_hour)

    return {
        "readiness": readiness,
        "weekend_minus_weekday": {
            "sleep_min": _delta(we_sleep, wd_sleep),
            "bedtime_hour_shift": _delta(we_bed, wd_bed),
            "steps": _delta(we_steps, wd_steps),
            "overnight_hrv_ms": _delta(we_hrv, wd_hrv),
        },
        "weekday_avg_sleep_min": _mean(wd_sleep),
        "weekend_avg_sleep_min": _mean(we_sleep),
    }


def detect_early_illness_spikes(
    session: Session, user_id: int, *, days: int = 30, anchor_date: str | None = None
) -> dict[str, Any]:
    """Detect 2+ consecutive recent nights of elevated RHR and/or suppressed HRV."""
    readiness = compute_data_readiness(session, user_id, anchor_date=anchor_date)["modules"][
        "early_illness_detection"
    ]
    start_date, end_date = _date_bounds(days, anchor_date)
    rollups = _load_rollups_map(session, user_id, start_date, end_date)
    ordered = [rollups[k] for k in sorted(rollups.keys())]

    rhrs = [r.resting_hr for r in ordered if r.resting_hr is not None]
    hrvs = [r.overnight_hrv for r in ordered if r.overnight_hrv is not None]
    rhr_mean = statistics.fmean(rhrs) if len(rhrs) >= 7 else None
    rhr_sd = statistics.stdev(rhrs) if len(rhrs) >= 7 else None
    hrv_mean = statistics.fmean(hrvs) if len(hrvs) >= 7 else None
    hrv_sd = statistics.stdev(hrvs) if len(hrvs) >= 7 else None

    skin_temp_info = compute_skin_temp_baseline(session, user_id, end_date, window_days=14)
    skin_baseline_c: float | None = skin_temp_info["baseline_c"]
    skin_daily_map: dict[str, float] = skin_temp_info["daily_temps_c"]

    flagged_dates: list[dict[str, Any]] = []
    for r in ordered[-7:]:
        rhr_spike = (
            rhr_mean is not None
            and r.resting_hr is not None
            and (
                r.resting_hr - rhr_mean >= 3.0
                or (rhr_sd and (r.resting_hr - rhr_mean) / rhr_sd >= 1.0)
            )
        )
        hrv_drop = (
            hrv_mean is not None
            and r.overnight_hrv is not None
            and hrv_sd is not None
            and hrv_sd > 0
            and (r.overnight_hrv - hrv_mean) / hrv_sd <= -1.0
        )
        day_skin_c = skin_daily_map.get(r.date)
        skin_delta_c = (
            round(day_skin_c - skin_baseline_c, 2)
            if day_skin_c is not None and skin_baseline_c is not None
            else None
        )
        skin_temp_spike = bool(
            skin_delta_c is not None and skin_delta_c >= SKIN_TEMP_ELEVATED_DELTA_C
        )
        if rhr_spike or hrv_drop or skin_temp_spike:
            flagged_dates.append(
                {
                    "local_date": r.date,
                    "resting_hr": r.resting_hr,
                    "overnight_hrv": r.overnight_hrv,
                    "skin_temp_delta_c": skin_delta_c,
                    "rhr_spike": bool(rhr_spike),
                    "hrv_drop": bool(hrv_drop),
                    "skin_temp_spike": skin_temp_spike,
                }
            )

    consecutive_alert = len(flagged_dates) >= 2
    return {
        "readiness": readiness,
        "alert": consecutive_alert,
        "baseline": {
            "resting_hr_mean": round(rhr_mean, 1) if rhr_mean is not None else None,
            "overnight_hrv_mean": round(hrv_mean, 1) if hrv_mean is not None else None,
            "skin_temp_baseline_c": skin_baseline_c,
        },
        "recent_flagged_nights": flagged_dates,
    }


def analyze_fatigue_and_deload(
    session: Session, user_id: int, *, weeks: int = 10, anchor_date: str | None = None
) -> dict[str, Any]:
    """Compare weekly gym tonnage/sets against weekly RHR, HRV, and Energy Score."""
    readiness = compute_data_readiness(session, user_id, anchor_date=anchor_date)["modules"][
        "fatigue_deload_timing"
    ]
    start_date, end_date = _date_bounds(weeks * 7, anchor_date)
    rollups = _load_rollups_map(session, user_id, start_date, end_date)
    sessions = (
        session.execute(
            select(WorkoutSession).where(
                WorkoutSession.user_id == user_id,
                WorkoutSession.deleted_utc.is_(None),
                WorkoutSession.local_date >= start_date,
                WorkoutSession.local_date <= end_date,
            )
        )
        .scalars()
        .all()
    )
    sess_dates = {s.session_id: s.local_date for s in sessions}
    sets = (
        session.execute(
            select(WorkoutSet).where(
                WorkoutSet.user_id == user_id,
                WorkoutSet.deleted_utc.is_(None),
                WorkoutSet.session_id.in_(list(sess_dates.keys()) or [-1]),
            )
        )
        .scalars()
        .all()
    )

    weekly_sets: dict[str, int] = defaultdict(int)
    weekly_tonnage: dict[str, float] = defaultdict(float)
    for st in sets:
        d_str = sess_dates.get(st.session_id)
        if not d_str:
            continue
        iso = dt.date.fromisoformat(d_str).isocalendar()
        wk = f"{iso.year}-W{iso.week:02d}"
        weekly_sets[wk] += 1
        if st.reps:
            weekly_tonnage[wk] += float(st.weight_kg * st.reps)

    weekly_hrv: dict[str, list[float]] = defaultdict(list)
    weekly_rhr: dict[str, list[float]] = defaultdict(list)
    for d_str, r in rollups.items():
        iso = dt.date.fromisoformat(d_str).isocalendar()
        wk = f"{iso.year}-W{iso.week:02d}"
        if r.overnight_hrv is not None:
            weekly_hrv[wk].append(r.overnight_hrv)
        if r.resting_hr is not None:
            weekly_rhr[wk].append(r.resting_hr)

    all_weeks = sorted(set(weekly_sets.keys()) | set(weekly_hrv.keys()))
    timeline = [
        {
            "week": wk,
            "working_sets": weekly_sets.get(wk, 0),
            "tonnage_kg": round(weekly_tonnage.get(wk, 0.0), 1),
            "avg_overnight_hrv": _mean(weekly_hrv.get(wk, [])),
            "avg_resting_hr": _mean(weekly_rhr.get(wk, [])),
        }
        for wk in all_weeks[-weeks:]
    ]
    return {
        "readiness": readiness,
        "weeks": timeline,
    }


def analyze_gym_session_predictors(
    session: Session, user_id: int, *, days: int = 90, anchor_date: str | None = None
) -> dict[str, Any]:
    """Compare prior-night sleep & morning HRV on higher- vs lower-tonnage gym days."""
    readiness = compute_data_readiness(session, user_id, anchor_date=anchor_date)["modules"][
        "gym_session_predictors"
    ]
    start_date, end_date = _date_bounds(days, anchor_date)
    rollups = _load_rollups_map(session, user_id, start_date, end_date)
    sessions = (
        session.execute(
            select(WorkoutSession).where(
                WorkoutSession.user_id == user_id,
                WorkoutSession.deleted_utc.is_(None),
                WorkoutSession.local_date >= start_date,
                WorkoutSession.local_date <= end_date,
            )
        )
        .scalars()
        .all()
    )
    session_tonnage: dict[str, float] = defaultdict(float)
    sess_dates = {s.session_id: s.local_date for s in sessions}
    sets = (
        session.execute(
            select(WorkoutSet).where(
                WorkoutSet.user_id == user_id,
                WorkoutSet.deleted_utc.is_(None),
                WorkoutSet.session_id.in_(list(sess_dates.keys()) or [-1]),
            )
        )
        .scalars()
        .all()
    )
    for st in sets:
        d_str = sess_dates.get(st.session_id)
        if d_str and st.reps:
            session_tonnage[d_str] += float(st.weight_kg * st.reps)

    tonnages = [v for v in session_tonnage.values() if v > 0]
    median_ton = statistics.median(tonnages) if tonnages else None
    high_sleep, low_sleep = [], []
    high_hrv, low_hrv = [], []
    if median_ton is not None:
        for d_str, ton in session_tonnage.items():
            r = rollups.get(d_str)
            if r is None:
                continue
            is_high = ton >= median_ton
            if r.sleep_total_min is not None:
                (high_sleep if is_high else low_sleep).append(float(r.sleep_total_min))
            if r.overnight_hrv is not None:
                (high_hrv if is_high else low_hrv).append(r.overnight_hrv)

    return {
        "readiness": readiness,
        "sessions_with_tonnage": len(tonnages),
        "median_tonnage_kg": round(median_ton, 1) if median_ton is not None else None,
        "high_vs_low_output_delta": {
            "prior_sleep_min": _delta(high_sleep, low_sleep),
            "morning_hrv_ms": _delta(high_hrv, low_hrv),
        },
    }


def analyze_post_meal_hr_energy(
    session: Session, user_id: int, *, days: int = 60, anchor_date: str | None = None
) -> dict[str, Any]:
    """Measure post-meal delta-HR and Energy drain aligned to meal logged_ts_utc (t0)."""
    readiness = compute_data_readiness(session, user_id, anchor_date=anchor_date)["modules"][
        "post_meal_hr_energy"
    ]
    start_date, end_date = _date_bounds(days, anchor_date)
    meals = (
        session.execute(
            select(MealEntry).where(
                MealEntry.user_id == user_id,
                MealEntry.deleted_utc.is_(None),
                MealEntry.local_date >= start_date,
                MealEntry.local_date <= end_date,
            )
        )
        .scalars()
        .all()
    )
    if not meals:
        return {"readiness": readiness, "meals_analyzed": 0, "top_hr_triggers": []}

    hr_rows = session.execute(
        select(HeartRate5m.bucket_ts_utc, HeartRate5m.bpm).where(
            HeartRate5m.user_id == user_id,
            HeartRate5m.local_date >= start_date,
            HeartRate5m.local_date <= end_date,
        )
    ).all()
    act_rows = session.execute(
        select(Activity15m.bucket_ts_utc, Activity15m.steps).where(
            Activity15m.user_id == user_id,
            Activity15m.local_date >= start_date,
            Activity15m.local_date <= end_date,
        )
    ).all()
    energy_raw = session.execute(
        select(EnergyScore5m.local_date, EnergyScore5m.slot_index, EnergyScore5m.score).where(
            EnergyScore5m.user_id == user_id,
            EnergyScore5m.local_date >= start_date,
            EnergyScore5m.local_date <= end_date,
        )
    ).all()
    energy_rows = [
        (
            int(dt.datetime.fromisoformat(d_str).replace(tzinfo=dt.UTC).timestamp()) + slot * 300,
            sc,
        )
        for d_str, slot, sc in energy_raw
    ]

    by_food: dict[str, list[float]] = defaultdict(list)
    by_food_energy: dict[str, list[float]] = defaultdict(list)
    analyzed = 0

    for m in meals:
        t0 = m.logged_ts_utc
        # Movement filter: skip if >= 500 steps in [t0, t0 + 2.5h]
        post_steps = sum(s for ts, s in act_rows if t0 <= ts <= t0 + 9000)
        if post_steps >= 500:
            continue
        pre_hr = [bpm for ts, bpm in hr_rows if t0 - 2700 <= ts <= t0 - 300]
        post_hr = [bpm for ts, bpm in hr_rows if t0 + 1800 <= ts <= t0 + 9000]
        if not pre_hr or not post_hr:
            continue
        analyzed += 1
        delta_hr = statistics.fmean(post_hr) - statistics.fmean(pre_hr)
        by_food[m.name].append(delta_hr)

        pre_e = [sc for ts, sc in energy_rows if t0 - 900 <= ts <= t0 + 300]
        post_e = [sc for ts, sc in energy_rows if t0 + 7200 <= ts <= t0 + 10800]
        if pre_e and post_e:
            by_food_energy[m.name].append(statistics.fmean(post_e) - statistics.fmean(pre_e))

    triggers = [
        {
            "food_name": name,
            "occurrences": len(deltas),
            "mean_delta_hr_bpm": round(statistics.fmean(deltas), 1),
            "mean_energy_delta": _mean(by_food_energy.get(name, [])),
        }
        for name, deltas in by_food.items()
        if len(deltas) >= 2
    ]
    triggers.sort(key=lambda x: x["mean_delta_hr_bpm"], reverse=True)

    return {
        "readiness": readiness,
        "meals_analyzed": analyzed,
        "top_hr_triggers": triggers[:10],
    }


def analyze_multi_sensor_sleep_calibration(
    session: Session, user_id: int, *, days: int = 120, anchor_date: str | None = None
) -> dict[str, Any]:
    """Quantify watch sleep onset/wake error vs daily_notes ground-truth sleep times."""
    readiness = compute_data_readiness(session, user_id, anchor_date=anchor_date)["modules"][
        "multi_sensor_sleep_calibration"
    ]
    start_date, end_date = _date_bounds(days, anchor_date)
    notes = (
        session.execute(
            select(DailyNote).where(
                DailyNote.user_id == user_id,
                DailyNote.deleted_utc.is_(None),
                DailyNote.local_date >= start_date,
                DailyNote.local_date <= end_date,
                DailyNote.actual_sleep_start.is_not(None),
                DailyNote.actual_sleep_end.is_not(None),
            )
        )
        .scalars()
        .all()
    )
    sessions = (
        session.execute(
            select(SleepSession).where(
                SleepSession.user_id == user_id,
                SleepSession.is_nap == 0,
                SleepSession.local_date >= start_date,
                SleepSession.local_date <= end_date,
            )
        )
        .scalars()
        .all()
    )
    watch_by_date: dict[str, SleepSession] = {}
    for s in sessions:
        prev = watch_by_date.get(s.local_date)
        if prev is None or s.total_min > prev.total_min:
            watch_by_date[s.local_date] = s

    duration_errors: list[float] = []
    for n in notes:
        ws = watch_by_date.get(n.local_date)
        if ws is None or not n.actual_sleep_start or not n.actual_sleep_end:
            continue
        sh, sm = map(int, n.actual_sleep_start.split(":"))
        eh, em = map(int, n.actual_sleep_end.split(":"))
        gt_min = (eh * 60 + em) - (sh * 60 + sm)
        if gt_min <= 0:
            gt_min += 1440
        duration_errors.append(float(ws.total_min - gt_min))

    return {
        "readiness": readiness,
        "paired_nights": len(duration_errors),
        "watch_minus_ground_truth_min": _mean(duration_errors),
    }


MODULE_RUNNERS = {
    "late_meal": analyze_late_meal_sleep_impact,
    "caffeine": analyze_caffeine_fluid_cutoff,
    "neat": analyze_neat_compensation,
    "weekend": analyze_weekend_drift,
    "illness": detect_early_illness_spikes,
    "fatigue": analyze_fatigue_and_deload,
    "gym_predictors": analyze_gym_session_predictors,
    "post_meal": analyze_post_meal_hr_energy,
    "sleep_calibration": analyze_multi_sensor_sleep_calibration,
}


def run_coach_analytics(
    session: Session,
    user_id: int,
    *,
    modules: list[str] | None = None,
    days: int = 60,
    anchor_date: str | None = None,
) -> dict[str, Any]:
    """Run selected (or all) deterministic cross-domain coach analytics."""
    selected = list(MODULE_RUNNERS.keys()) if not modules or "all" in modules else modules
    results: dict[str, Any] = {}
    for mod in selected:
        fn = MODULE_RUNNERS.get(mod)
        if fn is None:
            continue
        if mod == "fatigue":
            results[mod] = fn(
                session, user_id, weeks=max(4, math.ceil(days / 7)), anchor_date=anchor_date
            )
        else:
            results[mod] = fn(session, user_id, days=days, anchor_date=anchor_date)

    return {
        "readiness": compute_data_readiness(session, user_id, anchor_date=anchor_date),
        "modules": results,
    }
