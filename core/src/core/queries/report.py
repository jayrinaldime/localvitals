"""Compact, LLM-friendly health intelligence report builder shared by API and local CLI."""

from __future__ import annotations

import datetime as dt
import json
import time
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from core.analytics.coach import compute_data_readiness
from core.analytics.correlations import compute_correlation
from core.analytics.metrics import format_duration_min
from core.analytics.skin_temp import compute_skin_temp_baseline
from core.analytics.trends import (
    build_scorecards,
    compute_baseline,
    compute_weekday_vs_weekend,
    detect_anomalies,
)
from core.db.connection import get_sync_version_token
from core.db.models import (
    DailyNote,
    DailyReadinessMetric,
    SleepRespiratoryRate,
    WorkoutExercise,
    WorkoutSchedule,
    WorkoutSession,
)
from core.queries.body import query_body_metrics_summary
from core.queries.device import (
    query_device_status,
    query_meta,
    query_watch_config,
)
from core.queries.diet import query_diet_day, query_diet_range
from core.queries.intraday import query_today_dashboard
from core.queries.merge import resolve_user_in_session
from core.queries.rollups import query_daily_rollups
from core.queries.schemas import DailyMetricRow, TrendRangePreset
from core.queries.tape import query_body_measurements_summary
from core.queries.workouts import query_exercise_history_and_prs, query_weekly_volume

REPORT_RANGE_DAYS: dict[TrendRangePreset, int] = {"7d": 7, "30d": 30, "90d": 90, "1y": 365}

CURATED_CORRELATIONS: list[tuple[str, str, int, str]] = [
    ("sleep_total_min", "energy_peak", 0, "Sleep duration vs. same-day energy peak"),
    ("overnight_hrv", "stress_avg", 0, "Overnight HRV vs. same-day avg stress"),
    ("steps", "sleep_deep_min", 1, "Daily steps vs. next-night deep sleep"),
    ("bedtime_hour", "sleep_efficiency_pct", 0, "Bedtime hour vs. sleep efficiency"),
]


def _fmt_local_hhmm(ts_utc: int, tz_offset_min: int) -> str:
    tz = dt.timezone(dt.timedelta(minutes=tz_offset_min))
    return dt.datetime.fromtimestamp(ts_utc, tz=tz).strftime("%Y-%m-%d %H:%M")


def _summarize_day_row(row: DailyMetricRow) -> dict[str, Any]:
    data = row.model_dump()
    data["sleep_total_formatted"] = format_duration_min(row.sleep_total_min)
    data["active_min"] = round(row.active_seconds / 60.0, 1) if row.active_seconds else 0.0
    return data


def _safe_json_loads(raw: str | None, default: Any) -> Any:
    if not raw:
        return default
    try:
        return json.loads(raw)
    except json.JSONDecodeError:
        return default


def _serialize_daily_note(row: DailyNote) -> dict[str, Any]:
    raw_naps = _safe_json_loads(row.nap_windows_json, [])
    raw_tags = _safe_json_loads(row.tags_json, [])
    return {
        "local_date": row.local_date,
        "actual_sleep_start": row.actual_sleep_start,
        "actual_sleep_end": row.actual_sleep_end,
        "actual_sleep_quality": row.actual_sleep_quality,
        "nap_windows": raw_naps if isinstance(raw_naps, list) else [],
        "tags": raw_tags if isinstance(raw_tags, list) else [],
        "notes": row.notes,
        "updated_utc": row.updated_utc,
    }


def _query_daily_notes_map(
    session: Session, user_id: int, start_date: str, end_date: str
) -> dict[str, dict[str, Any]]:
    try:
        rows = (
            session.execute(
                select(DailyNote)
                .where(
                    DailyNote.user_id == user_id,
                    DailyNote.deleted_utc.is_(None),
                    DailyNote.local_date >= start_date,
                    DailyNote.local_date <= end_date,
                )
                .order_by(DailyNote.local_date.desc())
            )
            .scalars()
            .all()
        )
    except Exception:
        return {}
    return {row.local_date: _serialize_daily_note(row) for row in rows}


def build_health_report(
    session: Session,
    *,
    range_preset: TrendRangePreset = "30d",
    target_date: str | None = None,
    step_goal: int = 8000,
    include_incomplete: bool = False,
    sync_version: str | None = None,
    user_ref: int | str | None = None,
) -> dict[str, Any]:
    """Build a compact JSON-serializable health intelligence report for a user profile."""
    user = resolve_user_in_session(session, user_ref)
    uid = user.user_id if user is not None else None
    version = (
        sync_version if sync_version is not None else get_sync_version_token(session, user_id=uid)
    )
    meta = query_meta(session, version, user_ref=uid)

    now_utc = int(time.time())
    hours_since_sync = (
        round((now_utc - meta.last_sync_utc) / 3600.0, 2)
        if meta.last_sync_utc is not None
        else None
    )

    current_year = dt.date.today().year
    age_years = (
        max(0, current_year - user.birth_year)
        if user is not None and user.birth_year is not None
        else None
    )

    profile_info = (
        {
            "user_id": user.user_id,
            "slug": user.slug,
            "display_name": user.display_name,
            "timezone": user.timezone,
            "unit_system": user.unit_system,
            "merge_strategy": user.merge_strategy,
            "birth_year": user.birth_year,
            "age_years": age_years,
            "sex": user.sex,
            "height_cm": user.height_cm,
        }
        if user is not None
        else None
    )

    report: dict[str, Any] = {
        "generated_at_local": dt.datetime.now().astimezone().isoformat(timespec="seconds"),
        "profile": profile_info,
        "meta": {
            "device": meta.device.model_dump() if meta.device else None,
            "devices": [d.model_dump() for d in meta.devices],
            "earliest_date": meta.earliest_date,
            "latest_date": meta.latest_date,
            "total_days": meta.total_days,
            "complete_days": meta.complete_days,
            "last_sync_utc": meta.last_sync_utc,
            "last_sync_status": meta.last_sync_status,
            "hours_since_last_sync": hours_since_sync,
            "latest_battery": (meta.latest_battery.model_dump() if meta.latest_battery else None),
        },
    }

    if user is None:
        report["error"] = "No user profile found in database. Create a profile first."
        return report

    if meta.total_days == 0 and not meta.devices:
        report["error"] = (
            f"No watch or health data found for profile '{user.slug}'. Pair a watch and sync first."
        )
        return report

    anchor_str = target_date or meta.latest_date or dt.date.today().isoformat()
    anchor_dt = dt.date.fromisoformat(anchor_str)
    days = REPORT_RANGE_DAYS[range_preset]
    start_dt = anchor_dt - dt.timedelta(days=days - 1)
    prev_end_dt = start_dt - dt.timedelta(days=1)
    prev_start_dt = prev_end_dt - dt.timedelta(days=days - 1)
    fetch_start = min(prev_start_dt, anchor_dt - dt.timedelta(days=29))

    start_str = start_dt.isoformat()
    prev_start_str = prev_start_dt.isoformat()
    prev_end_str = prev_end_dt.isoformat()
    base_30_start = (anchor_dt - dt.timedelta(days=29)).isoformat()

    notes_map = _query_daily_notes_map(session, user.user_id, start_str, anchor_str)

    # 1. Target Day (Intraday Summary)
    today_resp = query_today_dashboard(
        session, anchor_str, step_goal=step_goal, user_id=user.user_id
    )
    energy_drivers: dict[str, int] = {}
    for pt in today_resp.energy:
        if pt.driver:
            energy_drivers[pt.driver] = energy_drivers.get(pt.driver, 0) + 1
    top_drivers = sorted(energy_drivers.items(), key=lambda kv: kv[1], reverse=True)[:5]

    spo2_dips_95 = [p for p in today_resp.spo2 if p.min_spo2 < 95]
    spo2_dips_90 = [p for p in today_resp.spo2 if p.min_spo2 < 90]

    report["today"] = {
        "date": today_resp.date,
        "wear_coverage_pct": today_resp.wear_coverage_pct,
        "hr_slots_count": today_resp.hr_slots_count,
        "expected_hr_slots": today_resp.expected_hr_slots,
        "is_complete": today_resp.is_complete,
        "kpis": [
            {
                "key": k.key,
                "title": k.title,
                "value": k.formatted_value,
                "unit": k.unit,
                "subtitle": k.subtitle,
                "status_badge": k.status_badge,
                "delta": k.delta.model_dump() if k.delta else None,
            }
            for k in today_resp.kpis
        ],
        "hr_zones": today_resp.hr_zones.model_dump(),
        "stress_zones": today_resp.stress_zones.model_dump(),
        "energy_top_drivers": [{"driver": d, "slots_5m": c} for d, c in top_drivers],
        "spo2_dips": {
            "below_95_hours": [
                {"time": p.time_label, "min": p.min_spo2, "max": p.max_spo2} for p in spo2_dips_95
            ],
            "below_90_count": len(spo2_dips_90),
        },
        "sleep_sessions": [
            {
                "is_nap": s.is_nap,
                "start_local": _fmt_local_hhmm(s.start_ts_utc, s.tz_offset_min),
                "end_local": _fmt_local_hhmm(s.end_ts_utc, s.tz_offset_min),
                "total_min": s.total_min,
                "total_formatted": format_duration_min(s.total_min),
                "deep_min": s.deep_min,
                "light_min": s.light_min,
                "rem_min": s.rem_min,
                "awake_min": s.awake_min,
                "efficiency_pct": s.efficiency_pct,
            }
            for s in today_resp.sleep_sessions
        ],
        "point_measurements": [pm.model_dump() for pm in today_resp.point_measurements],
        "alerts": [a.model_dump() for a in today_resp.alerts],
        "daily_note": notes_map.get(anchor_str),
    }

    # 2. Multi-day rollups, baselines, trends, anomalies, correlations
    all_rows = query_daily_rollups(session, user.user_id, fetch_start.isoformat(), anchor_str)

    curr_raw = [r for r in all_rows if start_str <= r.date <= anchor_str]
    prev_raw = [r for r in all_rows if prev_start_str <= r.date <= prev_end_str]
    base_raw = [r for r in all_rows if base_30_start <= r.date <= anchor_str]

    curr_rows = [r for r in curr_raw if include_incomplete or r.is_complete]
    prev_rows = [r for r in prev_raw if include_incomplete or r.is_complete]
    base_rows = [r for r in base_raw if include_incomplete or r.is_complete]

    baseline_metrics = (
        "resting_hr",
        "overnight_hrv",
        "sleep_total_min",
        "stress_avg",
        "steps",
        "energy_peak",
    )
    baselines_obj = {
        m: compute_baseline(
            [float(getattr(r, m)) if getattr(r, m) is not None else None for r in base_rows]
        )
        for m in baseline_metrics
    }

    anomalies = detect_anomalies(
        curr_rows,
        {k: baselines_obj[k] for k in ("resting_hr", "overnight_hrv", "stress_avg")},
    )

    corr_range: Any = "30d" if range_preset == "7d" else range_preset
    corr_rows = base_rows if range_preset == "7d" else curr_rows
    correlations_out = []
    for x_m, y_m, lag, label in CURATED_CORRELATIONS:
        c = compute_correlation(corr_rows, corr_range, x_m, y_m, lag=lag)
        correlations_out.append(
            {
                "label": label,
                "x_metric": x_m,
                "y_metric": y_m,
                "lag_days": lag,
                "sample_size": c.sample_size,
                "pearson_r": c.pearson_r,
                "spearman_rho": c.spearman_rho,
                "strength": c.strength,
            }
        )

    report["trends"] = {
        "range": range_preset,
        "start_date": start_str,
        "end_date": anchor_str,
        "include_incomplete": include_incomplete,
        "complete_days_in_window": sum(1 for r in curr_raw if r.is_complete),
        "total_days_in_window": len(curr_raw),
        "baselines_30d": {
            k: (v.model_dump() if v is not None else None) for k, v in baselines_obj.items()
        },
        "scorecards": [sc.model_dump() for sc in build_scorecards(curr_rows, prev_rows)],
        "anomalies": [a.model_dump() for a in anomalies],
        "weekday_vs_weekend": [w.model_dump() for w in compute_weekday_vs_weekend(curr_rows)],
        "correlations": correlations_out,
        "recent_active_days": [
            _summarize_day_row(r)
            for r in curr_raw
            if r.wear_coverage_pct > 0 or r.steps is not None or r.sleep_total_min is not None
        ][-7:],
        "recent_notes": list(notes_map.values())[:7],
    }

    # 3. Device configs (actual + desired reconciliation status) & recent alerts
    dev_status = query_device_status(session, days=14, user_id=user.user_id)
    try:
        watch_config_status: dict[str, Any] | None = query_watch_config(
            session, user_id=user.user_id
        ).model_dump()
    except Exception:
        watch_config_status = None

    report["device_health"] = {
        "configs": [
            {
                "key": c.config_key,
                "config": _safe_json_loads(c.config_json, {}),
                "updated_utc": c.updated_utc,
            }
            for c in dev_status.configs
        ],
        "config_status": watch_config_status,
        "recent_alerts": [a.model_dump() for a in dev_status.alerts[:10]],
        "recent_syncs": [
            {
                "run_id": r.run_id,
                "status": r.status,
                "started_utc": r.started_utc,
                "finished_utc": r.finished_utc,
                "error": r.error_message,
            }
            for r in dev_status.sync_runs[:5]
        ],
    }

    # 4. Body metrics (weight, height, BMI & recent manual logs)
    try:
        body_summary = query_body_metrics_summary(session, user.user_id, limit=14)
        report["body_metrics"] = {
            "unit_system": body_summary.unit_system,
            "tape_unit": body_summary.tape_unit,
            "latest_weight_kg": (
                body_summary.latest_weight.weight_kg if body_summary.latest_weight else None
            ),
            "latest_weight_date": (
                body_summary.latest_weight.local_date if body_summary.latest_weight else None
            ),
            "latest_body_fat_pct": (
                body_summary.latest_weight.body_fat_pct if body_summary.latest_weight else None
            ),
            "latest_height_cm": body_summary.profile_height_cm,
            "latest_height_date": (
                body_summary.latest_height.local_date if body_summary.latest_height else None
            ),
            "bmi": body_summary.bmi,
            "bmi_category": body_summary.bmi_category,
            "composition": (
                body_summary.composition.model_dump() if body_summary.composition else None
            ),
            "derived": body_summary.derived.model_dump() if body_summary.derived else None,
            "weight_stats": (
                body_summary.weight_stats.model_dump() if body_summary.weight_stats else None
            ),
            "period_deltas": (
                body_summary.period_deltas.model_dump() if body_summary.period_deltas else None
            ),
            "recent_weight_logs": [
                {
                    "log_id": e.log_id,
                    "local_date": e.local_date,
                    "weight_kg": e.weight_kg,
                    "bmi": e.bmi,
                    "body_fat_pct": e.body_fat_pct,
                    "source": e.source,
                    "notes": e.notes,
                }
                for e in body_summary.weight_logs[:7]
            ],
            "weight_delta_30d_kg": body_summary.weight_delta_30d_kg,
            "height_delta_total_cm": body_summary.height_delta_total_cm,
            "recent_height_logs": [
                {
                    "log_id": e.log_id,
                    "local_date": e.local_date,
                    "height_cm": e.height_cm,
                    "notes": e.notes,
                }
                for e in body_summary.height_logs[:7]
            ],
        }
        try:
            tape_30d = query_body_measurements_summary(
                session, user.user_id, range_key="30d", limit=10
            )
            tape_90d = query_body_measurements_summary(
                session, user.user_id, range_key="90d", limit=10
            )
            if tape_30d.session_count > 0:
                report["body_metrics"]["tape_measurements"] = {
                    "session_count": tape_30d.session_count,
                    "latest_date": (
                        tape_30d.latest_session.local_date if tape_30d.latest_session else None
                    ),
                    "latest_parts": {
                        k: {
                            "label": v.label,
                            "latest_cm": v.latest_cm,
                            "delta_30d_cm": v.delta_cm,
                            "delta_30d_pct": v.delta_pct,
                            "delta_90d_cm": (
                                tape_90d.latest_parts[k].delta_cm
                                if k in tape_90d.latest_parts
                                else None
                            ),
                        }
                        for k, v in tape_30d.latest_parts.items()
                    },
                    "ratios": tape_30d.ratios.model_dump(),
                    "limb_symmetry": [s.model_dump() for s in tape_30d.limb_symmetry],
                    "biggest_impact_30d": [b.model_dump() for b in tape_30d.biggest_impact[:5]],
                }
            else:
                report["body_metrics"]["tape_measurements"] = None
        except Exception:
            report["body_metrics"]["tape_measurements"] = None
    except Exception:
        report["body_metrics"] = None

    # 5. Diet & nutrition summary (goal, today, 7d/30d adherence, Adaptive TDEE)
    try:
        diet_anchor = anchor_str
        diet_anchor_dt = anchor_dt
        diet_day = query_diet_day(session, user.user_id, diet_anchor)
        diet_7d = query_diet_range(
            session,
            user.user_id,
            from_date=(diet_anchor_dt - dt.timedelta(days=6)).isoformat(),
            to_date=diet_anchor,
        )
        diet_30d = query_diet_range(
            session,
            user.user_id,
            from_date=(diet_anchor_dt - dt.timedelta(days=29)).isoformat(),
            to_date=diet_anchor,
        )
        alcohol_days_7d = sum(1 for d in diet_7d.days if d.alcohol_kcal > 0)
        alcohol_days_30d = sum(1 for d in diet_30d.days if d.alcohol_kcal > 0)
        report["diet_summary"] = {
            "goal": {
                "goal_type": diet_day.goal.goal_type,
                "target_kcal": diet_day.goal.target_kcal,
                "target_protein_g": diet_day.goal.target_protein_g,
                "target_rate_kg_per_week": diet_day.goal.target_rate_kg_per_week,
                "target_body_fat_pct": diet_day.goal.target_body_fat_pct,
                "workout_eatback_pct": diet_day.goal.workout_eatback_pct,
                "water_goal_ml": diet_day.goal.water_goal_ml,
            },
            "today": {
                "local_date": diet_day.local_date,
                "kcal": diet_day.totals.kcal,
                "protein_g": diet_day.totals.protein_g,
                "carbs_g": diet_day.totals.carbs_g,
                "fat_g": diet_day.totals.fat_g,
                "water_ml": diet_day.totals.water_ml,
                "remaining_kcal": diet_day.goal_summary.remaining_kcal,
                "alert_polarity": diet_day.goal_summary.alert_polarity,
                "meal_count": diet_day.totals.meal_count,
                "recent_meals": [
                    {
                        "meal_type": e.meal_type,
                        "name": e.name,
                        "kcal": e.kcal,
                        "protein_g": e.protein_g,
                    }
                    for e in diet_day.entries[:8]
                ],
            },
            "avg_7d": {
                "avg_kcal": diet_7d.avg_kcal,
                "avg_protein_g": diet_7d.avg_protein_g,
                "avg_water_ml": diet_7d.avg_water_ml,
                "logged_days": diet_7d.logged_days,
                "alcohol_days": alcohol_days_7d,
            },
            "avg_30d": {
                "avg_kcal": diet_30d.avg_kcal,
                "avg_protein_g": diet_30d.avg_protein_g,
                "logged_days": diet_30d.logged_days,
                "alcohol_days": alcohol_days_30d,
            },
            "adaptive_tdee": diet_30d.adaptive_tdee.model_dump(),
        }
    except Exception:
        report["diet_summary"] = None

    # 6. Workouts & training load summary (recent sessions, adherence, weekly volume, PRs)
    try:
        w_anchor_dt = anchor_dt
        w_week_start_dt = w_anchor_dt - dt.timedelta(days=6)
        w_week_start_str = w_week_start_dt.isoformat()

        recent_sess_rows = (
            session.execute(
                select(WorkoutSession)
                .where(
                    WorkoutSession.user_id == user.user_id,
                    WorkoutSession.deleted_utc.is_(None),
                    WorkoutSession.local_date >= start_str,
                    WorkoutSession.local_date <= anchor_str,
                )
                .order_by(WorkoutSession.start_ts_utc.desc())
                .limit(10)
            )
            .scalars()
            .all()
        )
        sess_dates_7d = {
            s.local_date for s in recent_sess_rows if w_week_start_str <= s.local_date <= anchor_str
        }
        sess_count_7d = sum(
            1 for s in recent_sess_rows if w_week_start_str <= s.local_date <= anchor_str
        )

        sched_rows = (
            session.execute(
                select(WorkoutSchedule).where(
                    WorkoutSchedule.user_id == user.user_id,
                    WorkoutSchedule.deleted_utc.is_(None),
                    WorkoutSchedule.is_active == 1,
                )
            )
            .scalars()
            .all()
        )
        weekly_map = {
            s.day_of_week: s.plan_id
            for s in sched_rows
            if s.schedule_type == "weekly" and s.day_of_week is not None
        }
        override_map = {
            s.local_date: s.plan_id
            for s in sched_rows
            if s.schedule_type == "date_override" and s.local_date
        }
        scheduled_days = 0
        completed_scheduled = 0
        for offset in range(7):
            d = w_week_start_dt + dt.timedelta(days=offset)
            d_iso = d.isoformat()
            pid = override_map[d_iso] if d_iso in override_map else weekly_map.get(d.weekday())
            if pid is not None:
                scheduled_days += 1
                if d_iso in sess_dates_7d:
                    completed_scheduled += 1

        weekly_vol = query_weekly_volume(session, user.user_id, w_week_start_str, anchor_str)

        ex_rows = (
            session.execute(
                select(WorkoutExercise).where(
                    WorkoutExercise.user_id == user.user_id,
                    WorkoutExercise.deleted_utc.is_(None),
                    WorkoutExercise.is_archived == 0,
                    WorkoutExercise.muscle_group != "cardio",
                )
            )
            .scalars()
            .all()
        )
        exercise_prs: list[dict[str, Any]] = []
        for ex in ex_rows[:30]:
            hist = query_exercise_history_and_prs(session, user.user_id, ex.exercise_id, limit=15)
            if hist.prs.total_working_sets > 0:
                exercise_prs.append(
                    {
                        "exercise_id": ex.exercise_id,
                        "name": ex.name,
                        "muscle_group": ex.muscle_group,
                        "max_weight_kg": hist.prs.max_weight_kg,
                        "max_reps_at_max_weight": hist.prs.max_reps_at_max_weight,
                        "best_epley_1rm_kg": hist.prs.best_epley_1rm_kg,
                        "ready_to_progress": hist.ready_to_progress,
                    }
                )
        exercise_prs.sort(key=lambda x: x["best_epley_1rm_kg"], reverse=True)

        report["workouts"] = {
            "recent_sessions": [
                {
                    "session_id": s.session_id,
                    "local_date": s.local_date,
                    "title": s.title or s.workout_subtype,
                    "workout_type": s.workout_type,
                    "workout_subtype": s.workout_subtype,
                    "active_duration_min": round(s.active_duration_sec / 60.0, 1),
                    "calories_burned": s.calories_burned,
                    "calories_source": s.calories_source,
                    "avg_hr_bpm": s.avg_hr_bpm,
                    "max_hr_bpm": s.max_hr_bpm,
                }
                for s in recent_sess_rows
            ],
            "weekly_adherence": {
                "scheduled_days": scheduled_days,
                "completed_scheduled_days": completed_scheduled,
                "total_sessions_7d": sess_count_7d,
                "adherence_pct": (
                    round((completed_scheduled / scheduled_days) * 100, 1)
                    if scheduled_days > 0
                    else None
                ),
            },
            "weekly_volume": weekly_vol.model_dump(),
            "exercise_prs": exercise_prs[:10],
        }
    except Exception:
        report["workouts"] = None

    try:
        report["readiness"] = compute_data_readiness(session, user.user_id, anchor_date=anchor_str)
    except Exception:
        report["readiness"] = None

    # High-resolution wearable readiness & Helio Strap signals (skin temp, resp rate, PAI, BioCharge, OSA)
    try:
        skin_info = compute_skin_temp_baseline(session, user.user_id, anchor_str, window_days=14)
        readiness_row = session.scalars(
            select(DailyReadinessMetric)
            .where(
                DailyReadinessMetric.user_id == user.user_id,
                DailyReadinessMetric.local_date == anchor_str,
            )
            .order_by(DailyReadinessMetric.updated_utc.desc())
            .limit(1)
        ).first()
        resp_rows = list(
            session.scalars(
                select(SleepRespiratoryRate).where(
                    SleepRespiratoryRate.user_id == user.user_id,
                    SleepRespiratoryRate.local_date == anchor_str,
                )
            ).all()
        )
        resp_summary: dict[str, Any] | None = None
        if resp_rows:
            br_vals = [r.breaths_per_min for r in resp_rows]
            resp_summary = {
                "avg_breaths_per_min": round(sum(br_vals) / len(br_vals), 1),
                "min_breaths_per_min": round(min(br_vals), 1),
                "max_breaths_per_min": round(max(br_vals), 1),
                "event_count": sum(1 for r in resp_rows if r.is_event),
                "sample_count": len(resp_rows),
            }
        osa_summary: dict[str, Any] | None = None
        if readiness_row is not None and (
            readiness_row.osa_odi is not None or readiness_row.osa_score is not None
        ):
            osa_summary = {
                "odi": readiness_row.osa_odi,
                "score": readiness_row.osa_score,
            }
        has_any_signal = (
            readiness_row is not None
            or skin_info["today_temp_c"] is not None
            or resp_summary is not None
        )
        report["wearable_readiness"] = (
            {
                "date": anchor_str,
                "skin_temp_today_c": skin_info["today_temp_c"],
                "skin_temp_baseline_c": skin_info["baseline_c"],
                "skin_temp_delta_c": skin_info["delta_c"],
                "skin_temp_elevated": skin_info["elevated_flag"],
                "respiratory_rate": resp_summary,
                "pai": readiness_row.pai_score if readiness_row else None,
                "biocharge": readiness_row.biocharge_score if readiness_row else None,
                "overnight_hrv_rmssd": readiness_row.overnight_hrv_rmssd if readiness_row else None,
                "overnight_hrv_sdnn": readiness_row.overnight_hrv_sdnn if readiness_row else None,
                "resting_hr_bpm": readiness_row.resting_hr_bpm if readiness_row else None,
                "max_exercise_hr_bpm": readiness_row.max_exercise_hr_bpm if readiness_row else None,
                "afib_event_count": readiness_row.afib_event_count if readiness_row else 0,
                "osa_summary": osa_summary,
            }
            if has_any_signal
            else None
        )
    except Exception:
        report["wearable_readiness"] = None

    return report
