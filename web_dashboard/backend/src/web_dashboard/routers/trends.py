"""GET /api/v1/trends and /api/v1/correlations endpoints."""

from __future__ import annotations

import datetime as dt
from typing import Annotated, Literal

from fastapi import APIRouter, HTTPException, Query, Request

from core.analytics.correlations import ALLOWED_CORRELATION_METRICS, compute_correlation
from core.analytics.trends import (
    build_scorecards,
    compute_baseline,
    compute_weekday_vs_weekend,
    detect_anomalies,
)
from core.db.connection import get_sync_version_token
from core.queries.device import query_meta
from core.queries.merge import resolve_user_in_session
from core.queries.rollups import query_daily_rollups
from core.queries.schemas import CorrelationResponse, TrendRangePreset, TrendsResponse
from web_dashboard.cache import SyncAwareCache

router = APIRouter(prefix="/api/v1", tags=["trends"])

TREND_DAYS: dict[TrendRangePreset, int] = {"7d": 7, "30d": 30, "90d": 90, "1y": 365}


def _resolve_anchor(session, anchor: str | None, user_id: int | None) -> dt.date:  # type: ignore[no-untyped-def]
    if anchor:
        try:
            return dt.date.fromisoformat(anchor)
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=f"Invalid ISO date: {anchor}") from exc
    meta = query_meta(session, "0", user_ref=user_id)
    if meta.latest_date:
        return dt.date.fromisoformat(meta.latest_date)
    return dt.date.today()


@router.get("/trends", response_model=TrendsResponse)
def get_trends(
    request: Request,
    range: Annotated[TrendRangePreset, Query()] = "30d",
    anchor: Annotated[str | None, Query()] = None,
    include_incomplete: Annotated[bool, Query()] = False,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> TrendsResponse:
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

        def _compute() -> TrendsResponse:
            days = TREND_DAYS[range]
            start_dt = anchor_dt - dt.timedelta(days=days - 1)
            prev_end_dt = start_dt - dt.timedelta(days=1)
            prev_start_dt = prev_end_dt - dt.timedelta(days=days - 1)
            fetch_start = min(prev_start_dt, anchor_dt - dt.timedelta(days=29))

            if uid is None:
                return TrendsResponse(
                    range=range,
                    anchor_date=anchor_str,
                    start_date=start_dt.isoformat(),
                    end_date=anchor_str,
                    include_incomplete=include_incomplete,
                    complete_days=0,
                    scorecards=[],
                    anomalies=[],
                    weekday_vs_weekend=[],
                )

            all_rows = query_daily_rollups(session, uid, fetch_start.isoformat(), anchor_str)
            start_str = start_dt.isoformat()
            prev_start_str = prev_start_dt.isoformat()
            prev_end_str = prev_end_dt.isoformat()
            base_30_start = (anchor_dt - dt.timedelta(days=29)).isoformat()

            curr_raw = [r for r in all_rows if start_str <= r.date <= anchor_str]
            prev_raw = [r for r in all_rows if prev_start_str <= r.date <= prev_end_str]
            base_raw = [r for r in all_rows if base_30_start <= r.date <= anchor_str]

            curr_rows = [r for r in curr_raw if include_incomplete or r.is_complete]
            prev_rows = [r for r in prev_raw if include_incomplete or r.is_complete]
            base_rows = [r for r in base_raw if include_incomplete or r.is_complete]

            baselines = {
                m: compute_baseline(
                    [float(getattr(r, m)) if getattr(r, m) is not None else None for r in base_rows]
                )
                for m in ("resting_hr", "overnight_hrv", "stress_avg")
            }

            return TrendsResponse(
                range=range,
                anchor_date=anchor_str,
                start_date=start_str,
                end_date=anchor_str,
                include_incomplete=include_incomplete,
                complete_days=sum(1 for r in curr_raw if r.is_complete),
                scorecards=build_scorecards(curr_rows, prev_rows),
                anomalies=detect_anomalies(curr_rows, baselines),
                weekday_vs_weekend=compute_weekday_vs_weekend(curr_rows),
            )

        return cache.get_or_compute(
            version,
            f"trends:{uid}:{range}:{anchor_str}:{include_incomplete}",
            _compute,
        )


@router.get("/correlations", response_model=CorrelationResponse)
def get_correlations(
    request: Request,
    range: Annotated[Literal["30d", "90d", "1y"], Query()] = "30d",
    anchor: Annotated[str | None, Query()] = None,
    x: Annotated[str, Query()] = "sleep_total_min",
    y: Annotated[str, Query()] = "energy_peak",
    lag: Annotated[int, Query(ge=0, le=1)] = 0,
    include_incomplete: Annotated[bool, Query()] = False,
    user: Annotated[str | None, Query(description="User ID or slug")] = None,
) -> CorrelationResponse:
    if x not in ALLOWED_CORRELATION_METRICS or y not in ALLOWED_CORRELATION_METRICS:
        raise HTTPException(status_code=422, detail="Unsupported correlation metric")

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

        def _compute() -> CorrelationResponse:
            days = TREND_DAYS[range]
            start_dt = anchor_dt - dt.timedelta(days=days - 1)
            if uid is None:
                return CorrelationResponse(
                    range=range,
                    x_metric=x,
                    y_metric=y,
                    lag=lag,
                    sample_size=0,
                    strength="insufficient_data",
                    points=[],
                )
            rows = query_daily_rollups(session, uid, start_dt.isoformat(), anchor_str)
            active = [r for r in rows if include_incomplete or r.is_complete]
            return compute_correlation(active, range, x, y, lag=lag)

        return cache.get_or_compute(
            version,
            f"corr:{uid}:{range}:{anchor_str}:{x}:{y}:{lag}:{include_incomplete}",
            _compute,
        )
