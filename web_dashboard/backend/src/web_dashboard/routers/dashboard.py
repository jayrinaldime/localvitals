"""GET /api/v1/dashboard/today and /api/v1/dashboard/range endpoints."""

from __future__ import annotations

import datetime as dt
from typing import Annotated

from fastapi import APIRouter, HTTPException, Query, Request

from core.analytics.metrics import format_duration_min
from core.analytics.trends import compute_baseline, compute_period_delta, compute_sma
from core.db.connection import get_sync_version_token
from core.queries.device import query_meta
from core.queries.intraday import query_hr_1s_window, query_today_dashboard
from core.queries.merge import resolve_user_in_session
from core.queries.rollups import (
    aggregate_period_rollups,
    query_daily_rollups,
    query_time_of_day_heatmap,
)
from core.queries.schemas import (
    DailyMetricRow,
    Hr1sSample,
    Hr1sWindowResponse,
    KpiCardData,
    RangeDashboardResponse,
    RangePreset,
    TodayDashboardResponse,
)
from web_dashboard.cache import SyncAwareCache

router = APIRouter(prefix="/api/v1/dashboard", tags=["dashboard"])
intraday_router = APIRouter(prefix="/api/v1/intraday", tags=["intraday"])

RANGE_DAYS: dict[RangePreset, int] = {"7d": 7, "30d": 30, "90d": 90, "1y": 365}


def _parse_iso_date(value: str) -> dt.date:
    try:
        return dt.date.fromisoformat(value)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=f"Invalid ISO date: {value}") from exc


def _resolve_anchor(session, anchor: str | None, user_id: int | None) -> dt.date:  # type: ignore[no-untyped-def]
    if anchor:
        return _parse_iso_date(anchor)
    meta = query_meta(session, "0", user_ref=user_id)
    if meta.latest_date:
        return dt.date.fromisoformat(meta.latest_date)
    return dt.date.today()


def _mean(vals: list[float | None]) -> float | None:
    clean = [float(v) for v in vals if v is not None]
    if not clean:
        return None
    return sum(clean) / len(clean)


def _build_range_kpis(
    active_rows: list[DailyMetricRow],
    prev_rows: list[DailyMetricRow],
    range_preset: RangePreset,
    step_goal: int,
) -> list[KpiCardData]:
    prior_label = f"vs prior {range_preset.upper()}"

    def _vals(rows: list[DailyMetricRow], attr: str) -> list[float | None]:
        return [float(getattr(r, attr)) if getattr(r, attr) is not None else None for r in rows]

    energy_vals = _vals(active_rows, "energy_peak")
    sleep_vals = _vals(active_rows, "sleep_total_min")
    steps_vals = _vals(active_rows, "steps")
    rhr_vals = _vals(active_rows, "resting_hr")
    hrv_vals = _vals(active_rows, "overnight_hrv")
    stress_vals = _vals(active_rows, "stress_avg")
    spo2_mins = [r.spo2_min for r in active_rows if r.spo2_min is not None]

    energy_avg = _mean(energy_vals)
    sleep_avg = _mean(sleep_vals)
    steps_avg = _mean(steps_vals)
    rhr_avg = _mean(rhr_vals)
    hrv_avg = _mean(hrv_vals)
    stress_avg = _mean(stress_vals)
    min_spo2 = min(spo2_mins) if spo2_mins else None

    eff_avg = _mean(_vals(active_rows, "sleep_efficiency_pct"))
    logged_sleep_days = sum(1 for r in active_rows if r.sleep_source == "note")
    if sleep_avg is None:
        sleep_subtitle = "No sleep recorded"
    elif logged_sleep_days > 0:
        if eff_avg is not None:
            sleep_subtitle = f"{eff_avg:.0f}% eff · {logged_sleep_days}d logged"
        else:
            unit_lbl = "night" if logged_sleep_days == 1 else "nights"
            sleep_subtitle = f"From {logged_sleep_days} logged {unit_lbl}"
    elif eff_avg is not None:
        sleep_subtitle = f"{eff_avg:.0f}% avg efficiency"
    else:
        sleep_subtitle = "Watch sleep recorded"
    goal_pct = round(100.0 * steps_avg / step_goal, 0) if steps_avg and step_goal > 0 else None

    def _spark(vals: list[float | None]) -> list[float | None]:
        if len(vals) <= 30:
            return vals
        step = max(1, len(vals) // 30)
        return vals[::step]

    return [
        KpiCardData(
            key="energy",
            title="Energy Peak",
            value=round(energy_avg, 1) if energy_avg is not None else None,
            formatted_value=f"{energy_avg:.0f}" if energy_avg is not None else "—",
            unit="/ 100",
            subtitle=f"{range_preset.upper()} daily avg peak",
            delta=compute_period_delta(
                "energy_peak", energy_vals, _vals(prev_rows, "energy_peak"), prior_label
            ),
            sparkline=_spark(energy_vals),
        ),
        KpiCardData(
            key="sleep",
            title="Sleep Avg",
            value=round(sleep_avg, 1) if sleep_avg is not None else None,
            formatted_value=format_duration_min(sleep_avg),
            unit="",
            subtitle=sleep_subtitle,
            delta=compute_period_delta(
                "sleep_total_min", sleep_vals, _vals(prev_rows, "sleep_total_min"), prior_label
            ),
            status_badge=("Logged" if logged_sleep_days > 0 else None),
            sparkline=_spark(sleep_vals),
        ),
        KpiCardData(
            key="steps",
            title="Daily Steps",
            value=round(steps_avg, 0) if steps_avg is not None else None,
            formatted_value=f"{steps_avg:,.0f}" if steps_avg is not None else "—",
            unit="",
            subtitle=(
                f"{goal_pct:.0f}% of {step_goal:,} goal" if goal_pct is not None else "No step data"
            ),
            delta=compute_period_delta("steps", steps_vals, _vals(prev_rows, "steps"), prior_label),
            sparkline=_spark(steps_vals),
        ),
        KpiCardData(
            key="resting_hr",
            title="Resting HR",
            value=round(rhr_avg, 1) if rhr_avg is not None else None,
            formatted_value=f"{rhr_avg:.1f}" if rhr_avg is not None else "—",
            unit="bpm",
            subtitle=f"{range_preset.upper()} avg resting HR",
            delta=compute_period_delta(
                "resting_hr", rhr_vals, _vals(prev_rows, "resting_hr"), prior_label
            ),
            sparkline=_spark(rhr_vals),
        ),
        KpiCardData(
            key="overnight_hrv",
            title="Overnight HRV",
            value=round(hrv_avg, 1) if hrv_avg is not None else None,
            formatted_value=f"{hrv_avg:.0f}" if hrv_avg is not None else "—",
            unit="ms",
            subtitle=f"{range_preset.upper()} nocturnal avg",
            delta=compute_period_delta(
                "overnight_hrv", hrv_vals, _vals(prev_rows, "overnight_hrv"), prior_label
            ),
            sparkline=_spark(hrv_vals),
        ),
        KpiCardData(
            key="stress_spo2",
            title="Stress & SpO2",
            value=round(stress_avg, 1) if stress_avg is not None else None,
            formatted_value=f"{stress_avg:.0f}" if stress_avg is not None else "—",
            unit=(f"· {min_spo2}% min" if min_spo2 is not None else "pts"),
            subtitle=f"{range_preset.upper()} avg stress",
            delta=compute_period_delta(
                "stress_avg", stress_vals, _vals(prev_rows, "stress_avg"), prior_label
            ),
            status_badge=("SpO2 Dip" if min_spo2 is not None and min_spo2 < 95 else None),
            sparkline=_spark(stress_vals),
        ),
    ]


@router.get("/today", response_model=TodayDashboardResponse)
def get_today_dashboard(
    request: Request,
    date: Annotated[str | None, Query(description="Local date YYYY-MM-DD")] = None,
    step_goal: Annotated[int, Query(ge=500, le=100000)] = 8000,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> TodayDashboardResponse:
    session_factory = request.app.state.session_factory
    cache: SyncAwareCache = request.app.state.cache
    with session_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        uid = resolved.user_id if resolved else None
        anchor_dt = _resolve_anchor(session, date, uid)
        target = anchor_dt.isoformat()
        version = get_sync_version_token(session, user_id=uid)
        return cache.get_or_compute(
            version,
            f"today:{uid}:{target}:{step_goal}",
            lambda: query_today_dashboard(session, target, step_goal=step_goal, user_id=uid),
        )


@router.get("/range", response_model=RangeDashboardResponse)
def get_range_dashboard(
    request: Request,
    range: Annotated[RangePreset, Query()] = "7d",
    anchor: Annotated[str | None, Query(description="End date YYYY-MM-DD")] = None,
    include_incomplete: Annotated[bool, Query()] = False,
    step_goal: Annotated[int, Query(ge=500, le=100000)] = 8000,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> RangeDashboardResponse:
    session_factory = request.app.state.session_factory
    cache: SyncAwareCache = request.app.state.cache
    with session_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        uid = resolved.user_id if resolved else None
        anchor_dt = _resolve_anchor(session, anchor, uid)
        anchor_str = anchor_dt.isoformat()
        version = get_sync_version_token(session, user_id=uid)

        def _compute() -> RangeDashboardResponse:
            days = RANGE_DAYS[range]
            start_dt = anchor_dt - dt.timedelta(days=days - 1)
            prev_end_dt = start_dt - dt.timedelta(days=1)
            prev_start_dt = prev_end_dt - dt.timedelta(days=days - 1)
            # Need at least 30 days of trailing history for personal baselines
            base_start_dt = min(prev_start_dt, anchor_dt - dt.timedelta(days=29))

            if uid is None:
                return RangeDashboardResponse(
                    range=range,
                    anchor_date=anchor_str,
                    start_date=start_dt.isoformat(),
                    end_date=anchor_str,
                    include_incomplete=include_incomplete,
                    complete_days=0,
                    total_days_with_data=0,
                    kpis=[],
                    daily=[],
                    sma7={},
                    baselines={},
                )

            all_rows = query_daily_rollups(
                session,
                uid,
                base_start_dt.isoformat(),
                anchor_str,
            )
            start_str = start_dt.isoformat()
            prev_start_str = prev_start_dt.isoformat()
            prev_end_str = prev_end_dt.isoformat()
            base_30_start = (anchor_dt - dt.timedelta(days=29)).isoformat()

            daily = [r for r in all_rows if start_str <= r.date <= anchor_str]
            prev_raw = [r for r in all_rows if prev_start_str <= r.date <= prev_end_str]
            base_raw = [r for r in all_rows if base_30_start <= r.date <= anchor_str]

            def _filter(rows: list[DailyMetricRow]) -> list[DailyMetricRow]:
                if include_incomplete:
                    return [r for r in rows if r.wear_coverage_pct > 0 or r.steps is not None]
                complete = [r for r in rows if r.is_complete]
                return (
                    complete
                    if complete
                    else [r for r in rows if r.wear_coverage_pct > 0 or r.steps is not None]
                )

            active_curr = _filter(daily)
            active_prev = _filter(prev_raw)
            active_base = [r for r in base_raw if include_incomplete or r.is_complete]

            metrics_for_sma = [
                "resting_hr",
                "overnight_hrv",
                "sleep_total_min",
                "steps",
                "stress_avg",
                "energy_peak",
            ]
            sma7: dict[str, list[float | None]] = {}
            baselines = {}
            for m in metrics_for_sma:
                series = [
                    (
                        float(getattr(r, m))
                        if getattr(r, m) is not None and (include_incomplete or r.is_complete)
                        else None
                    )
                    for r in daily
                ]
                sma7[m] = compute_sma(series, window=7)
                baselines[m] = compute_baseline(
                    [
                        float(getattr(r, m)) if getattr(r, m) is not None else None
                        for r in active_base
                    ]
                )

            kpis = _build_range_kpis(active_curr, active_prev, range, step_goal)

            weekly_rollups = (
                aggregate_period_rollups(daily, "week", include_incomplete) if range == "1y" else []
            )
            monthly_rollups = (
                aggregate_period_rollups(daily, "month", include_incomplete)
                if range == "1y"
                else []
            )
            heatmap = (
                query_time_of_day_heatmap(session, uid, start_str, anchor_str)
                if range in ("30d", "90d")
                else []
            )

            return RangeDashboardResponse(
                range=range,
                anchor_date=anchor_str,
                start_date=start_str,
                end_date=anchor_str,
                include_incomplete=include_incomplete,
                complete_days=sum(1 for r in daily if r.is_complete),
                total_days_with_data=sum(
                    1 for r in daily if r.wear_coverage_pct > 0 or r.steps is not None
                ),
                kpis=kpis,
                daily=daily,
                sma7=sma7,
                baselines=baselines,
                weekly_rollups=weekly_rollups,
                monthly_rollups=monthly_rollups,
                time_of_day_heatmap=heatmap,
            )

        return cache.get_or_compute(
            version,
            f"range:{uid}:{range}:{anchor_str}:{include_incomplete}:{step_goal}",
            _compute,
        )


@intraday_router.get("/hr-1s", response_model=Hr1sWindowResponse)
def get_hr_1s_window(
    request: Request,
    start_ts: Annotated[int, Query(description="Window start epoch UTC (seconds)")],
    end_ts: Annotated[int, Query(description="Window end epoch UTC (seconds)")],
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> Hr1sWindowResponse:
    """Unpack lossless 1 Hz heart rate blocks for an on-demand zoom window."""
    if end_ts < start_ts:
        raise HTTPException(status_code=422, detail="end_ts must be >= start_ts")
    if end_ts - start_ts > 86400:
        raise HTTPException(status_code=422, detail="Window cannot exceed 24 hours (86400s)")
    session_factory = request.app.state.session_factory
    with session_factory() as session:
        resolved = resolve_user_in_session(session, user)
        if user is not None and resolved is None:
            raise HTTPException(status_code=404, detail=f"User profile '{user}' not found")
        if resolved is None:
            return Hr1sWindowResponse(start_ts=start_ts, end_ts=end_ts, sample_count=0, samples=[])
        raw_samples = query_hr_1s_window(session, resolved.user_id, start_ts, end_ts)
        samples = [Hr1sSample(ts_utc=s["ts_utc"], bpm=s["bpm"]) for s in raw_samples]
        return Hr1sWindowResponse(
            start_ts=start_ts,
            end_ts=end_ts,
            sample_count=len(samples),
            samples=samples,
        )
