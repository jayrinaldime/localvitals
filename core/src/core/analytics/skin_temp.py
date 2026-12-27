"""Rolling 14-day nocturnal/on-wrist skin temperature baseline & deviation analytics."""

from __future__ import annotations

import datetime as dt
import statistics
from collections import defaultdict
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from core.db.models import DailyReadinessMetric, SkinTemperature1m

SKIN_TEMP_ELEVATED_DELTA_C = 0.5
MIN_BASELINE_DAYS = 3


def compute_daily_skin_temp_map(
    session: Session,
    user_id: int,
    start_date: str,
    end_date: str,
) -> dict[str, float]:
    """Return {local_date: mean_temp_c} preferring nocturnal (00:00-07:00) 1m samples."""
    rows = list(
        session.scalars(
            select(SkinTemperature1m).where(
                SkinTemperature1m.user_id == user_id,
                SkinTemperature1m.local_date >= start_date,
                SkinTemperature1m.local_date <= end_date,
            )
        ).all()
    )
    nocturnal: dict[str, list[float]] = defaultdict(list)
    all_day: dict[str, list[float]] = defaultdict(list)
    for r in rows:
        all_day[r.local_date].append(r.temp_c)
        if r.minute_index < 420 or r.minute_index >= 1320:
            nocturnal[r.local_date].append(r.temp_c)

    out: dict[str, float] = {}
    for ldate in sorted(all_day.keys()):
        vals = nocturnal.get(ldate) if len(nocturnal.get(ldate, [])) >= 10 else all_day[ldate]
        if vals:
            out[ldate] = round(statistics.fmean(vals), 2)

    # Fallback to daily_readiness_metrics.avg_skin_temp_c for any missing dates
    readiness_rows = list(
        session.scalars(
            select(DailyReadinessMetric).where(
                DailyReadinessMetric.user_id == user_id,
                DailyReadinessMetric.local_date >= start_date,
                DailyReadinessMetric.local_date <= end_date,
                DailyReadinessMetric.avg_skin_temp_c.is_not(None),
            )
        ).all()
    )
    for r_row in readiness_rows:
        if r_row.local_date not in out and r_row.avg_skin_temp_c is not None:
            out[r_row.local_date] = round(float(r_row.avg_skin_temp_c), 2)

    return out


def compute_skin_temp_baseline(
    session: Session,
    user_id: int,
    anchor_date: str,
    *,
    window_days: int = 14,
) -> dict[str, Any]:
    """Compute rolling 14-day personal skin temperature baseline and daily delta (°C)."""
    anchor_dt = dt.date.fromisoformat(anchor_date)
    start_dt = anchor_dt - dt.timedelta(days=window_days)
    temp_map = compute_daily_skin_temp_map(
        session, user_id, start_dt.isoformat(), anchor_dt.isoformat()
    )

    today_temp = temp_map.get(anchor_date)
    baseline_vals = [val for ldate, val in sorted(temp_map.items()) if ldate < anchor_date]
    baseline_c = (
        round(statistics.fmean(baseline_vals), 2)
        if len(baseline_vals) >= MIN_BASELINE_DAYS
        else None
    )
    delta_c = (
        round(today_temp - baseline_c, 2)
        if today_temp is not None and baseline_c is not None
        else None
    )
    return {
        "date": anchor_date,
        "today_temp_c": today_temp,
        "baseline_c": baseline_c,
        "baseline_days": len(baseline_vals),
        "delta_c": delta_c,
        "elevated_flag": bool(delta_c is not None and delta_c >= SKIN_TEMP_ELEVATED_DELTA_C),
        "daily_temps_c": temp_map,
    }
